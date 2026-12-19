package com.yavqo.helloworld

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.util.Random
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal enum class CallPhase { Connecting, Listening, Thinking, Speaking }

internal sealed interface CallEvent {
    data object Ready : CallEvent
    data class Phase(val phase: CallPhase) : CallEvent
    data class UserText(val text: String) : CallEvent
    data class SunlightText(val text: String) : CallEvent
    data class Error(val message: String) : CallEvent
    data object Ended : CallEvent
}

/**
 * Live voice call with Sunlight through the Gemini Live API (model gemini-4-live,
 * thinking level HIGH). Raw WebSocket over TLS, 16 kHz PCM up, 24 kHz PCM down.
 */
internal class SunlightCall(
    private val key: String,
    private val onEvent: (CallEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var stopped = false
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var wsOutput: java.io.OutputStream? = null
    private val writeLock = Any()
    private val audioQueue = Channel<ByteArray>(Channel.UNLIMITED)
    private val pending = AtomicInteger(0)
    @Volatile private var track: AudioTrack? = null
    @Volatile private var record: AudioRecord? = null
    @Volatile private var micOpen = false
    @Volatile private var modelBusy = false
    @Volatile private var speaking = false
    @Volatile private var lastPhase: CallPhase? = null
    @Volatile private var videoReady = false

    fun start() {
        scope.launch { runCall() }
    }

    fun stop() {
        stopped = true
        micOpen = false
        runCatching { socket?.close() }
        audioQueue.close()
        scope.cancel()
    }

    /** Send one JPEG frame as video input. The Live API takes about 1 frame per second. */
    fun sendVideo(jpeg: ByteArray) {
        if (stopped || !videoReady || jpeg.isEmpty()) return
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        sendJson(
            JSONObject().put(
                "realtimeInput",
                JSONObject().put(
                    "video",
                    JSONObject().put("data", b64).put("mimeType", "image/jpeg"),
                ),
            ).toString(),
        )
    }

    private suspend fun runCall() {
        if (key.isBlank()) {
            onEvent(CallEvent.Error("Missing Gemini API key. Add GEMINI_API_KEY and rebuild."))
            onEvent(CallEvent.Ended)
            return
        }
        try {
            val s = SSLSocketFactory.getDefault().createSocket() as SSLSocket
            socket = s
            s.connect(InetSocketAddress(HOST, 443), 15_000)
            s.soTimeout = 0
            s.startHandshake()
            val input = s.inputStream
            val output = s.outputStream
            val wsKey = Base64.encodeToString(ByteArray(16).also { Random().nextBytes(it) }, Base64.NO_WRAP)
            val request = "GET $PATH?key=$key HTTP/1.1\r\n" +
                "Host: $HOST\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $wsKey\r\n" +
                "Sec-WebSocket-Version: 13\r\n\r\n"
            output.write(request.toByteArray(Charsets.UTF_8))
            output.flush()
            val status = readLine(input)
            if (!status.contains("101")) {
                onEvent(CallEvent.Error("Could not connect to Gemini Live."))
                return
            }
            while (readLine(input).isNotEmpty()) { /* skip headers */ }
            wsOutput = output
            sendJson(setupMessage())
            scope.launch { playbackLoop() }
            scope.launch { micLoop() }

            while (!stopped && currentCoroutineContext().isActive) {
                val frame = readFrame(input) ?: break
                when (frame.opcode) {
                    0x1, 0x2 -> handleServerMessage(String(frame.payload, Charsets.UTF_8))
                    0x9 -> synchronized(writeLock) { writeFrame(output, 0xA, frame.payload) }
                    0x8 -> {
                        val code = if (frame.payload.size >= 2) {
                            ((frame.payload[0].toInt() and 0xFF) shl 8) or (frame.payload[1].toInt() and 0xFF)
                        } else 1000
                        val reason = if (frame.payload.size > 2) {
                            String(frame.payload, 2, frame.payload.size - 2)
                        } else ""
                        if (!stopped && code != 1000) {
                            onEvent(CallEvent.Error(reason.ifBlank { "Call closed by Sunlight ($code)." }))
                        }
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!stopped) onEvent(CallEvent.Error(e.message ?: "Call failed."))
        } finally {
            micOpen = false
            if (!stopped) {
                runCatching { socket?.close() }
                onEvent(CallEvent.Ended)
            }
        }
    }

    private fun setupMessage(): String = JSONObject()
        .put(
            "setup",
            JSONObject()
                .put("model", MODEL)
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                        .put("thinkingConfig", JSONObject().put("thinkingLevel", "HIGH")),
                )
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)),
                    ),
                ),
        )
        .toString()

    private fun sendJson(text: String) {
        if (stopped) return
        val out = wsOutput ?: return
        synchronized(writeLock) {
            runCatching { writeFrame(out, 0x1, text.toByteArray(Charsets.UTF_8)) }
        }
    }

    private fun handleServerMessage(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        json.optJSONObject("error")?.let { err ->
            onEvent(CallEvent.Error(err.optString("message").ifBlank { "Sunlight call failed." }))
            return
        }
        if (json.has("setupComplete")) {
            videoReady = true
            onEvent(CallEvent.Ready)
            modelBusy = false
            setPhase(CallPhase.Listening)
            updateMic()
            return
        }
        val sc = json.optJSONObject("serverContent") ?: return
        if (sc.optBoolean("interrupted")) {
            clearAudio()
            modelBusy = false
            speaking = false
            setPhase(CallPhase.Listening)
            updateMic()
        }
        sc.optJSONObject("inputTranscription")?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { onEvent(CallEvent.UserText(it)) }
        sc.optJSONObject("outputTranscription")?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { onEvent(CallEvent.SunlightText(it)) }
        var gotAudio = false
        val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inline = part.optJSONObject("inlineData") ?: continue
                val data = inline.optString("data")
                if (data.isEmpty()) continue
                val bytes = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull() ?: continue
                pending.incrementAndGet()
                if (audioQueue.trySend(bytes).isFailure) pending.decrementAndGet()
                gotAudio = true
            }
        }
        if (gotAudio) {
            modelBusy = true
            if (!speaking) {
                speaking = true
                setPhase(CallPhase.Speaking)
            }
            updateMic()
        }
        val status = sc.optString("interactionStatus")
        if (sc.optBoolean("turnComplete")) {
            if (status.endsWith("IDLE") || status.isEmpty()) {
                modelBusy = false
                speaking = false
                setPhase(CallPhase.Listening)
            } else {
                modelBusy = true
                speaking = false
                setPhase(CallPhase.Thinking)
            }
            updateMic()
        } else if (status.endsWith("IN_PROGRESS") && !speaking) {
            modelBusy = true
            setPhase(CallPhase.Thinking)
            updateMic()
        }
    }

    private fun setPhase(phase: CallPhase) {
        if (lastPhase == phase) return
        lastPhase = phase
        onEvent(CallEvent.Phase(phase))
    }

    private fun updateMic() {
        micOpen = !modelBusy && pending.get() == 0
    }

    private fun clearAudio() {
        while (audioQueue.tryReceive().isSuccess) { /* drop queued audio */ }
        pending.set(0)
        runCatching {
            track?.let { t ->
                t.pause()
                t.flush()
                t.play()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun micLoop() {
        val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, 6400),
            )
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            onEvent(CallEvent.Error("Can't open the microphone."))
            rec?.release()
            return
        }
        record = rec
        runCatching { rec.startRecording() }
        val buffer = ByteArray(3200)
        try {
            while (!stopped && currentCoroutineContext().isActive) {
                val n = rec.read(buffer, 0, buffer.size)
                if (n <= 0) {
                    delay(20)
                    continue
                }
                if (!micOpen) continue
                val b64 = Base64.encodeToString(buffer, 0, n, Base64.NO_WRAP)
                sendJson(
                    JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "audio",
                            JSONObject().put("data", b64).put("mimeType", "audio/pcm;rate=16000"),
                        ),
                    ).toString(),
                )
            }
        } finally {
            runCatching { rec.stop() }
            runCatching { rec.release() }
            record = null
        }
    }

    private suspend fun playbackLoop() {
        var at: AudioTrack? = null
        try {
            while (!stopped && currentCoroutineContext().isActive) {
                val chunk = audioQueue.receiveCatching().getOrNull() ?: break
                if (at == null) {
                    val min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    at = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build(),
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(24000)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .build(),
                        )
                        .setBufferSizeInBytes(maxOf(min, 24000 * 2))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    track = at
                    at.play()
                }
                val t = at
                if (t != null) {
                    runCatching { t.write(chunk, 0, chunk.size) }
                }
                pending.decrementAndGet()
                updateMic()
            }
        } finally {
            runCatching { at?.stop() }
            runCatching { at?.release() }
            track = null
        }
    }

    private companion object {
        const val HOST = "generativelanguage.googleapis.com"
        const val PATH = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val MODEL = "models/gemini-4-live"
        const val SYSTEM_PROMPT =
            "You are Sunlight, the friendly AI assistant inside Yavqo Messages. " +
                "You are on a live voice call with the user. Reply in the user's language. " +
                "Speak in clear, warm, natural sentences. Keep answers short unless the user asks for detail. " +
                "Do not use markdown, lists or symbols that cannot be spoken. " +
                "The user can share the phone camera or the screen with you as images during the call. " +
                "When you get an image, look at it and use it in your answer when it helps."
    }
}
