package com.yavqo.helloworld

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

data class YavqoAccount(
    val id: String,
    val handle: String,
    val name: String,
    val bio: String,
    val avatarUrl: String,
    val verified: Boolean,
)

data class YavqoSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
)

data class DirectMessage(
    val id: String,
    val senderId: String,
    val recipientId: String,
    val body: String,
    val createdAt: String,
    val kind: String,
    val durationMs: Long,
    val editedAt: String?,
    val readAt: String?,
)

/**
 * Supabase email sign-in, the `id_accounts` table (Yavqo accounts),
 * direct messages, typing state and voice files in Storage.
 * The app key is public. Calls use the signed-in user's token.
 */
object YavqoBackend {

    const val BASE = "https://ikjugnimawkoatkbvpgk.supabase.co"
    private const val KEY = "sb_publishable_X4TxQSmN52bx_1bf6jIMPQ_8c2k81CM"
    private const val PREFS = "yavqo_auth"
    private const val VOICE_BUCKET = "messenger-attachments"
    private const val ACCOUNT_FIELDS = "id,handle,display_name,bio,avatar_url,isVerified"
    private const val MESSAGE_FIELDS =
        "id,sender_id,recipient_id,body,created_at,kind,duration_ms,edited_at,read_at"
    private const val ACCOUNTS_PATH =
        "/rest/v1/id_accounts?select=$ACCOUNT_FIELDS&order=created_at.desc&limit=200"

    fun savedSession(context: Context): YavqoSession? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val access = prefs.getString("access_token", null) ?: return null
        val refresh = prefs.getString("refresh_token", null) ?: return null
        return YavqoSession(
            accessToken = access,
            refreshToken = refresh,
            userId = prefs.getString("user_id", "").orEmpty(),
            email = prefs.getString("email", "").orEmpty(),
        )
    }

    fun signOut(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            remove("access_token")
            remove("refresh_token")
            remove("user_id")
            remove("email")
        }
    }

    suspend fun signIn(context: Context, email: String, password: String): YavqoSession =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .toString()
            val (code, text) = request(
                "POST",
                "$BASE/auth/v1/token?grant_type=password",
                body = body,
                bearer = null,
            )
            if (code !in 200..299) {
                throw IOException(readError(text, "Sign in failed. Check your email and password."))
            }
            val session = sessionFrom(JSONObject(text), email.trim())
            saveSession(context, session)
            session
        }

    /** All accounts in `id_accounts`, newest first. */
    suspend fun listAccounts(context: Context): List<YavqoAccount> = withContext(Dispatchers.IO) {
        val text = authed(context, "GET", ACCOUNTS_PATH)
        val rows = JSONArray(text)
        (0 until rows.length()).map { index -> rows.getJSONObject(index).toAccount() }
    }

    /** The signed-in user's own row in `id_accounts`, if one exists. */
    suspend fun myAccount(context: Context): YavqoAccount? = withContext(Dispatchers.IO) {
        val session = savedSession(context) ?: throw IOException("Please sign in again.")
        val text = authed(
            context,
            "GET",
            "/rest/v1/id_accounts?select=$ACCOUNT_FIELDS&user_id=eq.${session.userId}&limit=1",
        )
        val rows = JSONArray(text)
        if (rows.length() == 0) null else rows.getJSONObject(0).toAccount()
    }

    /** Text and voice messages between two `id_accounts` accounts, oldest first. */
    suspend fun listDirectMessages(
        context: Context,
        meId: String,
        otherId: String,
    ): List<DirectMessage> = withContext(Dispatchers.IO) {
        val text = authed(
            context,
            "GET",
            "/rest/v1/messenger_direct_messages?select=$MESSAGE_FIELDS" +
                "&or=(and(sender_id.eq.$meId,recipient_id.eq.$otherId)," +
                "and(sender_id.eq.$otherId,recipient_id.eq.$meId))" +
                "&order=created_at.asc&limit=300",
        )
        val rows = JSONArray(text)
        (0 until rows.length()).map { index -> rows.getJSONObject(index).toMessage() }
    }

    suspend fun sendDirectMessage(
        context: Context,
        meId: String,
        otherId: String,
        body: String,
    ) = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("sender_id", meId)
            .put("recipient_id", otherId)
            .put("body", body)
            .put("kind", "text")
            .toString()
        authed(
            context,
            "POST",
            "/rest/v1/messenger_direct_messages",
            body = payload,
            prefer = "return=minimal",
        )
        clearTyping(context, meId, otherId)
    }

    suspend fun sendVoiceMessage(
        context: Context,
        meId: String,
        otherId: String,
        storagePath: String,
        durationMs: Long,
    ) = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("sender_id", meId)
            .put("recipient_id", otherId)
            .put("body", storagePath)
            .put("kind", "voice")
            .put("duration_ms", durationMs)
            .toString()
        authed(
            context,
            "POST",
            "/rest/v1/messenger_direct_messages",
            body = payload,
            prefer = "return=minimal",
        )
    }

    suspend fun editDirectMessage(context: Context, messageId: String, newBody: String) =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("body", newBody)
                .put("edited_at", Instant.now().toString())
                .toString()
            authed(
                context,
                "PATCH",
                "/rest/v1/messenger_direct_messages?id=eq.$messageId",
                body = payload,
                prefer = "return=minimal",
            )
        }

    suspend fun deleteDirectMessage(context: Context, messageId: String) =
        withContext(Dispatchers.IO) {
            authed(
                context,
                "DELETE",
                "/rest/v1/messenger_direct_messages?id=eq.$messageId",
                prefer = "return=minimal",
            )
        }

    /** Marks all messages from [otherId] to [meId] as read. */
    suspend fun markRead(context: Context, meId: String, otherId: String) =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("read_at", Instant.now().toString()).toString()
            authed(
                context,
                "PATCH",
                "/rest/v1/messenger_direct_messages?recipient_id=eq.$meId" +
                    "&sender_id=eq.$otherId&read_at=is.null",
                body = payload,
                prefer = "return=minimal",
            )
        }

    suspend fun setTyping(context: Context, meId: String, otherId: String) =
        withContext(Dispatchers.IO) {
            val payload = JSONArray().put(
                JSONObject()
                    .put("account_id", meId)
                    .put("peer_id", otherId)
                    .put("updated_at", Instant.now().toString()),
            ).toString()
            authed(
                context,
                "POST",
                "/rest/v1/messenger_typing?on_conflict=account_id,peer_id",
                body = payload,
                prefer = "resolution=merge-duplicates,return=minimal",
            )
        }

    suspend fun clearTyping(context: Context, meId: String, otherId: String) =
        withContext(Dispatchers.IO) {
            runCatching {
                authed(
                    context,
                    "DELETE",
                    "/rest/v1/messenger_typing?account_id=eq.$meId&peer_id=eq.$otherId",
                    prefer = "return=minimal",
                )
            }
        }

    suspend fun isPeerTyping(context: Context, meId: String, otherId: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val text = authed(
                    context,
                    "GET",
                    "/rest/v1/messenger_typing?select=updated_at&account_id=eq.$otherId" +
                        "&peer_id=eq.$meId&limit=1",
                )
                val rows = JSONArray(text)
                if (rows.length() == 0) return@runCatching false
                val stamp = rows.getJSONObject(0).optString("updated_at")
                val updated = runCatching { OffsetDateTime.parse(stamp).toInstant() }.getOrNull()
                    ?: return@runCatching false
                val age = Instant.now().toEpochMilli() - updated.toEpochMilli()
                age in 0..6000
            }.getOrDefault(false)
        }

    /** Uploads a voice file and returns its Storage path. */
    suspend fun uploadVoice(context: Context, meId: String, file: File): String =
        withContext(Dispatchers.IO) {
            val path = "voice/$meId/${UUID.randomUUID()}.m4a"
            val token = freshToken(context)
            val url = "$BASE/storage/v1/object/$VOICE_BUCKET/$path"
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("apikey", KEY)
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "audio/mp4")
                setRequestProperty("x-upsert", "false")
            }
            try {
                connection.outputStream.use { it.write(file.readBytes()) }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val text = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw IOException(readError(text, "Could not send the voice message."))
                }
            } finally {
                connection.disconnect()
            }
            path
        }

    /** Downloads a voice file to [target] and returns its path. */
    suspend fun downloadVoice(context: Context, storagePath: String, target: File): String =
        withContext(Dispatchers.IO) {
            if (target.exists() && target.length() > 0) return@withContext target.absolutePath
            val token = freshToken(context)
            val url = "$BASE/storage/v1/object/authenticated/$VOICE_BUCKET/$storagePath"
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 30_000
                setRequestProperty("apikey", KEY)
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IOException("Could not load the voice message.")
                }
                target.parentFile?.mkdirs()
                connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
            } finally {
                connection.disconnect()
            }
            target.absolutePath
        }

    private suspend fun freshToken(context: Context): String {
        val session = savedSession(context) ?: throw IOException("Please sign in again.")
        return session.accessToken
    }

    private suspend fun authed(
        context: Context,
        method: String,
        path: String,
        body: String? = null,
        prefer: String? = null,
    ): String {
        val session = savedSession(context) ?: throw IOException("Please sign in again.")
        var (code, text) = request(
            method,
            BASE + path,
            body = body,
            bearer = session.accessToken,
            prefer = prefer,
        )
        if (code == 401) {
            val fresh = refresh(context, session) ?: throw IOException("Your session ended. Sign in again.")
            val retry = request(method, BASE + path, body = body, bearer = fresh.accessToken, prefer = prefer)
            code = retry.first
            text = retry.second
        }
        if (code !in 200..299) throw IOException(readError(text, "Request failed."))
        return text
    }

    private fun JSONObject.toAccount(): YavqoAccount {
        val handle = optString("handle")
        return YavqoAccount(
            id = getString("id"),
            handle = handle,
            name = optString("display_name").ifBlank { handle },
            bio = optString("bio"),
            avatarUrl = optString("avatar_url"),
            verified = optBoolean("isVerified", false),
        )
    }

    private fun JSONObject.toMessage(): DirectMessage = DirectMessage(
        id = getString("id"),
        senderId = getString("sender_id"),
        recipientId = getString("recipient_id"),
        body = optString("body"),
        createdAt = optString("created_at"),
        kind = optString("kind").ifBlank { "text" },
        durationMs = if (isNull("duration_ms")) 0L else optLong("duration_ms", 0L),
        editedAt = if (isNull("edited_at")) null else optString("edited_at"),
        readAt = if (isNull("read_at")) null else optString("read_at"),
    )

    private suspend fun refresh(context: Context, session: YavqoSession): YavqoSession? =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("refresh_token", session.refreshToken).toString()
            val (code, text) = request(
                "POST",
                "$BASE/auth/v1/token?grant_type=refresh_token",
                body = body,
                bearer = null,
            )
            if (code !in 200..299) return@withContext null
            val fresh = sessionFrom(JSONObject(text), session.email)
            saveSession(context, fresh)
            fresh
        }

    private fun sessionFrom(json: JSONObject, fallbackEmail: String): YavqoSession {
        val user = json.optJSONObject("user")
        val session = YavqoSession(
            accessToken = json.optString("access_token"),
            refreshToken = json.optString("refresh_token"),
            userId = user?.optString("id").orEmpty(),
            email = user?.optString("email").orEmpty().ifBlank { fallbackEmail },
        )
        if (session.accessToken.isBlank()) throw IOException("Sign in failed. Try again.")
        return session
    }

    private fun saveSession(context: Context, session: YavqoSession) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("access_token", session.accessToken)
            putString("refresh_token", session.refreshToken)
            putString("user_id", session.userId)
            putString("email", session.email)
        }
    }

    private fun request(
        method: String,
        url: String,
        body: String?,
        bearer: String?,
        prefer: String? = null,
    ): Pair<Int, String> {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("apikey", KEY)
            setRequestProperty("Authorization", "Bearer " + (bearer ?: KEY))
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            if (prefer != null) setRequestProperty("Prefer", prefer)
        }
        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            connection.disconnect()
        }
    }

    private fun readError(text: String, fallback: String): String {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return fallback
        val message = json.optString("error_description")
            .ifBlank { json.optString("msg") }
            .ifBlank { json.optString("message") }
        return message.ifBlank { fallback }
    }
}
