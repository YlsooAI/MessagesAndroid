package com.yavqo.helloworld

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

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

/**
 * Supabase email sign-in and the `id_accounts` table (Yavqo accounts).
 * The app key is public. Reads and writes use the signed-in user's token.
 */
object YavqoBackend {

    private const val BASE = "https://ikjugnimawkoatkbvpgk.supabase.co"
    private const val KEY = "sb_publishable_X4TxQSmN52bx_1bf6jIMPQ_8c2k81CM"
    private const val PREFS = "yavqo_auth"
    private const val ACCOUNTS_PATH =
        "/rest/v1/id_accounts?select=id,handle,display_name,bio,avatar_url,isVerified" +
            "&order=created_at.desc&limit=200"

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
        val session = savedSession(context) ?: throw IOException("Please sign in again.")
        var (code, text) = request("GET", BASE + ACCOUNTS_PATH, body = null, bearer = session.accessToken)
        if (code == 401) {
            val fresh = refresh(context, session) ?: throw IOException("Your session ended. Sign in again.")
            val retry = request("GET", BASE + ACCOUNTS_PATH, body = null, bearer = fresh.accessToken)
            code = retry.first
            text = retry.second
        }
        if (code !in 200..299) throw IOException(readError(text, "Could not load accounts."))
        val rows = JSONArray(text)
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val handle = row.optString("handle")
            YavqoAccount(
                id = row.getString("id"),
                handle = handle,
                name = row.optString("display_name").ifBlank { handle },
                bio = row.optString("bio"),
                avatarUrl = row.optString("avatar_url"),
                verified = row.optBoolean("isVerified", false),
            )
        }
    }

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
