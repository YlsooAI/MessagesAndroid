package com.yavqo.helloworld

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Calls the JarvisAI Responses API for the Sunlight chat.
 * JarvisAI does not support /v1/chat/completions, and it only answers in
 * streaming mode, so this reads the server-sent events and joins the text.
 */
object SunlightApi {

    private const val ENDPOINT = "https://jarvisai.to/v1/responses"
    private const val MODEL = "gpt-6-astra"

    data class Turn(val fromUser: Boolean, val text: String)

    suspend fun reply(history: List<Turn>, key: String = BuildConfig.JARVIS_API_KEY): String =
        withContext(Dispatchers.IO) {
            if (key.isBlank()) {
                throw IOException("Missing API key. Add JARVIS_API_KEY to local.properties and rebuild.")
            }
            val input = JSONArray()
            history.forEach { turn ->
                input.put(
                    JSONObject()
                        .put("role", if (turn.fromUser) "user" else "assistant")
                        .put("content", turn.text),
                )
            }
            val body = JSONObject()
                .put("model", MODEL)
                .put("stream", true)
                .put("input", input)
                .toString()

            val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 120_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "text/event-stream")
            }
            try {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val text = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw IOException(errorMessage(text).ifBlank { "Request failed ($code)" })
                }

                val streamed = StringBuilder()
                var completed: String? = null
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue
                        val json = runCatching { JSONObject(data) }.getOrNull() ?: continue
                        when (json.optString("type")) {
                            "response.output_text.delta" -> streamed.append(json.optString("delta"))
                            "response.output_text.done" ->
                                if (streamed.isEmpty()) streamed.append(json.optString("text"))
                            "response.completed" -> {
                                val text = extractText(json.optJSONObject("response")?.optJSONArray("output"))
                                if (text.isNotEmpty()) completed = text
                            }
                            "response.failed", "error" -> {
                                val message = json.optJSONObject("response")
                                    ?.optJSONObject("error")?.optString("message")
                                    ?: json.optJSONObject("error")?.optString("message")
                                    ?: json.optString("message")
                                throw IOException(message.ifBlank { "Sunlight request failed." })
                            }
                        }
                    }
                }
                val answer = (completed ?: streamed.toString()).trim()
                if (answer.isEmpty()) throw IOException("Sunlight sent an empty reply.")
                answer
            } finally {
                connection.disconnect()
            }
        }

    private fun errorMessage(text: String): String = runCatching {
        val json = JSONObject(text)
        json.optJSONObject("error")?.optString("message")
            ?: json.optString("message")
    }.getOrDefault("").orEmpty()

    private fun extractText(output: JSONArray?): String {
        if (output == null) return ""
        val out = StringBuilder()
        for (i in 0 until output.length()) {
            val item = output.optJSONObject(i) ?: continue
            val type = item.optString("type")
            if (type == "output_text" || type == "text") {
                out.append(item.optString("text"))
                continue
            }
            if (type != "message") continue
            val content = item.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.optJSONObject(j) ?: continue
                val partType = part.optString("type")
                if (partType == "output_text" || partType == "text") {
                    out.append(part.optString("text"))
                }
            }
        }
        return out.toString().trim()
    }
}
