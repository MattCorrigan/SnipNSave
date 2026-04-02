package com.mattcorrigan.snipnsave.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.mattcorrigan.snipnsave.db.EmbeddingGenerator
import com.mattcorrigan.snipnsave.db.SnipRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

object McpHandler {

    private const val TAG = "McpHandler"
    private const val PROTOCOL_VERSION = "2024-11-05"

    fun handle(context: Context, requestJson: String): String? {
        return try {
            val req = JSONObject(requestJson)
            val method = req.optString("method")
            val id = req.opt("id")

            when (method) {
                "initialize" -> buildResponse(
                    id, JSONObject()
                        .put("protocolVersion", PROTOCOL_VERSION)
                        .put("capabilities", JSONObject().put("tools", JSONObject()))
                        .put("serverInfo", JSONObject().put("name", "snipnsave").put("version", "1.0"))
                )
                "initialized" -> null // notification — no response
                "ping" -> buildResponse(id, JSONObject())
                "tools/list" -> buildResponse(id, JSONObject().put("tools", toolsList()))
                "tools/call" -> handleToolCall(context, req, id)
                else -> buildError(id, -32601, "Method not found: $method")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error handling MCP request", e)
            null
        }
    }

    private fun handleToolCall(context: Context, req: JSONObject, id: Any?): String {
        val params = req.getJSONObject("params")
        val name = params.getString("name")
        val args = params.optJSONObject("arguments") ?: JSONObject()

        return try {
            when (name) {
                "search_snips" -> {
                    val query = args.getString("query")
                    val threshold = args.optDouble("threshold", 0.3).toFloat()
                    val topK = args.optInt("top_k", 10)

                    val embedding = EmbeddingGenerator.generate(context, query)
                        ?: return buildError(id, -32603, "Failed to generate embedding for query")

                    val results = SnipRepository(context).findSimilar(embedding, topK)
                        .filter { (_, score) -> score >= threshold }

                    val text = if (results.isEmpty()) {
                        "No similar snips found for: \"$query\""
                    } else {
                        buildString {
                            appendLine("Found ${results.size} snip(s) matching \"$query\":\n")
                            results.forEachIndexed { i, (entry, score) ->
                                appendLine("${i + 1}. Match: ${"%.0f".format(score * 100)}%")
                                appendLine("   Caption: ${entry.caption}")
                                append("   Image URI: ${entry.imageUri}")
                                if (i < results.size - 1) append("\n\n")
                            }
                        }
                    }

                    buildResponse(
                        id, JSONObject().put(
                            "content", JSONArray().put(
                                JSONObject().put("type", "text").put("text", text)
                            )
                        )
                    )
                }

                "list_snips" -> {
                    val snips = SnipRepository(context).getAll()
                    val text = if (snips.isEmpty()) {
                        "No snips saved yet."
                    } else {
                        buildString {
                            appendLine("${snips.size} saved snip(s):\n")
                            snips.forEachIndexed { i, entry ->
                                appendLine("${i + 1}. ${entry.caption}")
                                appendLine("   ID: ${entry.id}")
                                append("   Image URI: ${entry.imageUri}")
                                if (i < snips.size - 1) append("\n\n")
                            }
                        }
                    }

                    buildResponse(
                        id, JSONObject().put(
                            "content", JSONArray().put(
                                JSONObject().put("type", "text").put("text", text)
                            )
                        )
                    )
                }

                "get_snip_image" -> {
                    val uri = args.getString("uri")
                    val base64 = readAndEncodeImage(context, uri)
                        ?: return buildError(id, -32603, "Could not read image at URI: $uri")

                    buildResponse(
                        id, JSONObject().put(
                            "content", JSONArray().put(
                                JSONObject()
                                    .put("type", "image")
                                    .put("data", base64)
                                    .put("mimeType", "image/jpeg")
                            )
                        )
                    )
                }

                else -> buildError(id, -32602, "Unknown tool: $name")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Tool call failed: $name", e)
            buildError(id, -32603, "Internal error: ${e.message}")
        }
    }

    private fun toolsList() = JSONArray().apply {
        put(
            JSONObject()
                .put("name", "search_snips")
                .put(
                    "description",
                    "Search saved screen snips by semantic similarity to a text query. " +
                        "Returns captions and image URIs of matching snips, ranked by relevance."
                )
                .put(
                    "inputSchema", JSONObject()
                        .put("type", "object")
                        .put(
                            "properties", JSONObject()
                                .put(
                                    "query", JSONObject()
                                        .put("type", "string")
                                        .put("description", "The search query text")
                                )
                                .put(
                                    "threshold", JSONObject()
                                        .put("type", "number")
                                        .put("description", "Minimum similarity score 0–1 (default 0.3)")
                                )
                                .put(
                                    "top_k", JSONObject()
                                        .put("type", "integer")
                                        .put("description", "Maximum results to return (default 10)")
                                )
                        )
                        .put("required", JSONArray().put("query"))
                )
        )
        put(
            JSONObject()
                .put("name", "list_snips")
                .put("description", "List all saved snips with their captions and image URIs.")
                .put(
                    "inputSchema", JSONObject()
                        .put("type", "object")
                        .put("properties", JSONObject())
                )
        )
        put(
            JSONObject()
                .put("name", "get_snip_image")
                .put("description", "Fetch the actual image for a snip by its URI. Returns the image inline so it can be viewed directly.")
                .put(
                    "inputSchema", JSONObject()
                        .put("type", "object")
                        .put(
                            "properties", JSONObject()
                                .put(
                                    "uri", JSONObject()
                                        .put("type", "string")
                                        .put("description", "The image_uri value returned by search_snips or list_snips")
                                )
                        )
                        .put("required", JSONArray().put("uri"))
                )
        )
    }

    private fun readAndEncodeImage(context: Context, uriString: String): String? {
        return try {
            val uri = Uri.parse(uriString)
            val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                // Decode bounds first to compute inSampleSize
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, bounds)
                val maxDim = 1024
                val scale = maxOf(bounds.outWidth, bounds.outHeight) / maxDim
                val opts = BitmapFactory.Options().apply { inSampleSize = maxOf(1, scale) }
                context.contentResolver.openInputStream(uri)?.use { s ->
                    BitmapFactory.decodeStream(s, null, opts)
                }
            } ?: return null

            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            bitmap.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read image: $uriString", e)
            null
        }
    }

    private fun buildResponse(id: Any?, result: JSONObject) = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id)
        .put("result", result)
        .toString()

    private fun buildError(id: Any?, code: Int, message: String) = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id)
        .put("error", JSONObject().put("code", code).put("message", message))
        .toString()
}
