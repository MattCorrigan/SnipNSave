package com.mattcorrigan.snipnsave.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.mattcorrigan.snipnsave.R
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.channels.Channel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class McpServerService : Service() {

    private var server: ApplicationEngine? = null
    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ensureChannel()
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        startServer()
        isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        server?.stop(1_000, 2_000)
        server = null
        super.onDestroy()
    }

    private fun startServer() {
        val context = applicationContext
        server = embeddedServer(CIO, port = PORT) {
            routing {
                get("/sse") {
                    val sessionId = UUID.randomUUID().toString()
                    val responseChannel = Channel<String>(Channel.UNLIMITED)
                    sessions[sessionId] = responseChannel

                    call.respond(object : io.ktor.http.content.OutgoingContent.WriteChannelContent() {
                        override val contentType = ContentType.Text.EventStream
                        override val headers = Headers.build {
                            append(HttpHeaders.CacheControl, "no-cache")
                            append(HttpHeaders.Connection, "keep-alive")
                            append("X-Accel-Buffering", "no")
                        }

                        override suspend fun writeTo(channel: ByteWriteChannel) {
                            val endpointUrl = "http://localhost:$PORT/messages?sessionId=$sessionId"
                            channel.writeStringUtf8("event: endpoint\ndata: $endpointUrl\n\n")
                            channel.flush()
                            try {
                                for (msg in responseChannel) {
                                    channel.writeStringUtf8("event: message\ndata: $msg\n\n")
                                    channel.flush()
                                }
                            } finally {
                                sessions.remove(sessionId)
                                responseChannel.close()
                            }
                        }
                    })
                }

                post("/messages") {
                    val sessionId = call.request.queryParameters["sessionId"].orEmpty()
                    val body = call.receiveText()
                    Log.d(TAG, "← $body")

                    val responseChannel = sessions[sessionId]
                    if (responseChannel != null) {
                        val response = McpHandler.handle(context, body)
                        if (response != null) {
                            Log.d(TAG, "→ $response")
                            responseChannel.send(response)
                        }
                    } else {
                        Log.w(TAG, "No session for id: $sessionId")
                    }

                    call.respond(HttpStatusCode.Accepted, "")
                }

                get("/health") {
                    call.respondText("SnipNSave MCP server running on port $PORT")
                }
            }
        }
        server?.start(wait = false)
        Log.i(TAG, "MCP server started on port $PORT")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun ensureChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "MCP Server", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("SnipNSave MCP Server")
        .setContentText("Listening on port $PORT  •  adb forward tcp:$PORT tcp:$PORT")
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setOngoing(true)
        .build()

    companion object {
        const val PORT = 7000

        @Volatile var isRunning = false
            private set

        private const val TAG = "McpServerService"
        private const val CHANNEL_ID = "snipnsave_mcp_channel"
        private const val NOTIFICATION_ID = 1003

        private val sessions = ConcurrentHashMap<String, Channel<String>>()

        fun start(context: Context) =
            context.startService(Intent(context, McpServerService::class.java))

        fun stop(context: Context) =
            context.stopService(Intent(context, McpServerService::class.java))
    }
}
