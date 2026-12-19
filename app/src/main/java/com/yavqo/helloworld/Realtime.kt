package com.yavqo.helloworld

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.util.Random
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Small Supabase Realtime client over a raw WebSocket (no extra libraries).
 * It listens for postgres changes on the direct message and typing tables.
 * Calls [onEvent] on a background thread for every change. Reconnects by itself.
 */
suspend fun realtimeUpdates(accessToken: String, onEvent: () -> Unit) {
    while (true) {
        runCatching { listenRealtime(accessToken, onEvent) }
        delay(3000)
    }
}

private suspend fun listenRealtime(accessToken: String, onEvent: () -> Unit) {
    val socket = SSLSocketFactory.getDefault()
        .createSocket() as SSLSocket
    try {
        socket.connect(InetSocketAddress(HOST, 443), 10_000)
        socket.soTimeout = 0
        socket.startHandshake()
        val input = socket.inputStream
        val output = socket.outputStream
        val writeLock = Any()

        val key = Base64.encodeToString(ByteArray(16).also { Random().nextBytes(it) }, Base64.NO_WRAP)
        val request = "GET /realtime/v1/websocket?apikey=$KEY&vsn=1.0.0 HTTP/1.1\r\n" +
            "Host: $HOST\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\n" +
            "Sec-WebSocket-Version: 13\r\n\r\n"
        output.write(request.toByteArray(Charsets.UTF_8))
        output.flush()

        val status = readLine(input)
        if (!status.contains("101")) return
        while (readLine(input).isNotEmpty()) { /* skip headers */ }

        fun send(text: String) {
            synchronized(writeLock) {
                writeFrame(output, 0x1, text.toByteArray(Charsets.UTF_8))
            }
        }

        fun join(table: String, ref: String) {
            val payload = JSONObject()
                .put(
                    "config",
                    JSONObject().put(
                        "postgres_changes",
                        JSONArray().put(
                            JSONObject()
                                .put("event", "*")
                                .put("schema", "public")
                                .put("table", table),
                        ),
                    ),
                )
                .put("access_token", accessToken)
            send(
                JSONObject()
                    .put("topic", "realtime:public:$table")
                    .put("event", "phx_join")
                    .put("payload", payload)
                    .put("ref", ref)
                    .toString(),
            )
        }

        join("messenger_direct_messages", "1")
        join("messenger_typing", "2")

        coroutineScope {
            val heartbeat = launch(Dispatchers.IO) {
                while (isActive) {
                    delay(25_000)
                    runCatching {
                        send(
                            JSONObject()
                                .put("topic", "phoenix")
                                .put("event", "heartbeat")
                                .put("payload", JSONObject())
                                .put("ref", "hb")
                                .toString(),
                        )
                    }
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    while (true) {
                        val frame = readFrame(input) ?: break
                        when (frame.opcode) {
                            0x1 -> onEvent()
                            0x9 -> synchronized(writeLock) { writeFrame(output, 0xA, frame.payload) }
                            0x8 -> break
                        }
                    }
                }
            } finally {
                heartbeat.cancel()
            }
        }
    } finally {
        runCatching { socket.close() }
    }
}

private const val HOST = "ikjugnimawkoatkbvpgk.supabase.co"
private const val KEY = "sb_publishable_X4TxQSmN52bx_1bf6jIMPQ_8c2k81CM"

internal class WsFrame(val opcode: Int, val payload: ByteArray)

internal fun readLine(input: InputStream): String {
    val builder = StringBuilder()
    while (true) {
        val b = input.read()
        if (b < 0 || b == '\n'.code) break
        if (b != '\r'.code) builder.append(b.toChar())
    }
    return builder.toString()
}

internal fun readExactly(input: InputStream, count: Int): ByteArray {
    val buffer = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = input.read(buffer, offset, count - offset)
        if (read < 0) throw java.io.EOFException()
        offset += read
    }
    return buffer
}

internal fun readFrame(input: InputStream): WsFrame? {
    val first = input.read()
    if (first < 0) return null
    val second = input.read()
    if (second < 0) return null
    val opcode = first and 0x0F
    val masked = (second and 0x80) != 0
    var length = (second and 0x7F).toLong()
    if (length == 126L) {
        val ext = readExactly(input, 2)
        length = ((ext[0].toInt() and 0xFF) shl 8 or (ext[1].toInt() and 0xFF)).toLong()
    } else if (length == 127L) {
        val ext = readExactly(input, 8)
        var value = 0L
        for (b in ext) value = (value shl 8) or (b.toLong() and 0xFF)
        length = value
    }
    val mask = if (masked) readExactly(input, 4) else null
    val payload = readExactly(input, length.toInt())
    if (mask != null) {
        for (i in payload.indices) {
            payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        }
    }
    return WsFrame(opcode, payload)
}

internal fun writeFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
    output.write(0x80 or opcode)
    val length = payload.size
    when {
        length < 126 -> output.write(0x80 or length)
        length < 65536 -> {
            output.write(0x80 or 126)
            output.write((length shr 8) and 0xFF)
            output.write(length and 0xFF)
        }
        else -> {
            output.write(0x80 or 127)
            var value = length.toLong()
            for (shift in 56 downTo 0 step 8) {
                output.write(((value shr shift) and 0xFF).toInt())
            }
        }
    }
    val mask = ByteArray(4).also { Random().nextBytes(it) }
    output.write(mask)
    val masked = ByteArray(length)
    for (i in 0 until length) {
        masked[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
    }
    output.write(masked)
    output.flush()
}
