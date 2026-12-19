package com.yavqo.helloworld.messenger

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.UUID

data class MessengerUser(val id: String, val name: String)

data class ChatSummary(
    val id: String,
    val title: String,
    val snippet: String,
    val timestamp: String,
    val unread: Int,
)

data class ChatMessage(
    val id: String,
    val senderId: String,
    val body: String,
    val createdAt: String,
    val outgoing: Boolean,
)

/**
 * Talks to the new `messenger_*` tables in the yavqo Supabase project through
 * the PostgREST API. The device gets one row in `messenger_users` on first run.
 */
object MessengerApi {

    private const val BASE = "https://ikjugnimawkoatkbvpgk.supabase.co/rest/v1"
    private const val KEY = "sb_publishable_X4TxQSmN52bx_1bf6jIMPQ_8c2k81CM"
    private const val PREFS = "messenger"
    private const val KEY_USER = "user_id"
    private const val KEY_DEVICE = "device_id"

    /** Returns this device's user row, creating it on first launch. */
    suspend fun ensureUser(context: Context): MessengerUser = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val deviceId = prefs.getString(KEY_DEVICE, null) ?: UUID.randomUUID().toString().also {
            prefs.edit { putString(KEY_DEVICE, it) }
        }

        val savedId = prefs.getString(KEY_USER, null)
        if (savedId != null) {
            val rows = JSONArray(
                request("GET", "/messenger_users?id=eq.$savedId&select=id,display_name&limit=1"),
            )
            if (rows.length() > 0) return@withContext rows.getJSONObject(0).toUser()
        }

        val existing = JSONArray(
            request("GET", "/messenger_users?device_id=eq.$deviceId&select=id,display_name&limit=1"),
        )
        if (existing.length() > 0) {
            val user = existing.getJSONObject(0).toUser()
            prefs.edit { putString(KEY_USER, user.id) }
            return@withContext user
        }

        val suffix = deviceId.filter(Char::isLetterOrDigit).takeLast(4).uppercase()
        val body = JSONObject()
            .put("device_id", deviceId)
            .put("handle", "u" + deviceId.replace("-", "").take(8))
            .put("display_name", "User $suffix")
        val created = JSONArray(
            request(
                "POST",
                "/messenger_users?select=id,display_name",
                body = body.toString(),
                prefer = "return=representation",
            ),
        )
        val user = created.getJSONObject(0).toUser()
        prefs.edit { putString(KEY_USER, user.id) }
        user
    }

    /** All users except me, so a chat can be started with any of them. */
    suspend fun listOtherUsers(me: MessengerUser): List<MessengerUser> = withContext(Dispatchers.IO) {
        val rows = JSONArray(
            request(
                "GET",
                "/messenger_users?select=id,display_name&id=neq.${me.id}&order=display_name.asc&limit=50",
            ),
        )
        (0 until rows.length()).map { rows.getJSONObject(it).toUser() }
    }

    /** Creates a user row for a contact that does not have a device yet. */
    suspend fun createContact(name: String): MessengerUser = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val body = JSONObject()
            .put("device_id", "contact-$id")
            .put("handle", "c" + id.replace("-", "").take(8))
            .put("display_name", name)
        val created = JSONArray(
            request(
                "POST",
                "/messenger_users?select=id,display_name",
                body = body.toString(),
                prefer = "return=representation",
            ),
        )
        created.getJSONObject(0).toUser()
    }

    /** Opens the direct chat with [other], or creates it if it does not exist. */
    suspend fun startDirectChat(me: MessengerUser, other: MessengerUser): String =
        withContext(Dispatchers.IO) {
            val myChats = chatIds(me.id)
            val otherChats = chatIds(other.id)
            val shared = myChats.intersect(otherChats)
            if (shared.isNotEmpty()) {
                val existing = JSONArray(
                    request(
                        "GET",
                        "/messenger_chats?id=in.(${shared.joinToString(",")})&is_group=eq.false&select=id&limit=1",
                    ),
                )
                if (existing.length() > 0) return@withContext existing.getJSONObject(0).getString("id")
            }

            val chat = JSONArray(
                request(
                    "POST",
                    "/messenger_chats?select=id",
                    body = JSONObject()
                        .put("is_group", false)
                        .put("created_by", me.id)
                        .toString(),
                    prefer = "return=representation",
                ),
            ).getJSONObject(0)
            val chatId = chat.getString("id")

            val members = JSONArray()
                .put(JSONObject().put("chat_id", chatId).put("user_id", me.id))
                .put(JSONObject().put("chat_id", chatId).put("user_id", other.id))
            request(
                "POST",
                "/messenger_chat_members",
                body = members.toString(),
                prefer = "return=minimal",
            )
            chatId
        }

    /** Inbox rows for [me], newest first, with preview and unread count. */
    suspend fun listConversations(me: MessengerUser): List<ChatSummary> = withContext(Dispatchers.IO) {
        val chatIds = chatIds(me.id)
        if (chatIds.isEmpty()) return@withContext emptyList()
        val inIds = chatIds.joinToString(",")

        val chats = JSONArray(
            request("GET", "/messenger_chats?id=in.($inIds)&select=id,title,created_at"),
        )
        val members = JSONArray(
            request("GET", "/messenger_chat_members?chat_id=in.($inIds)&select=chat_id,user_id"),
        )
        val userIds = (0 until members.length())
            .map { members.getJSONObject(it).getString("user_id") }
            .distinct()
        val users = if (userIds.isEmpty()) JSONArray() else JSONArray(
            request("GET", "/messenger_users?id=in.(${userIds.joinToString(",")})&select=id,display_name"),
        )
        val messages = JSONArray(
            request(
                "GET",
                "/messenger_messages?chat_id=in.($inIds)&select=chat_id,sender_id,body,created_at" +
                    "&order=created_at.desc&limit=300",
            ),
        )
        val receipts = JSONArray(
            request("GET", "/messenger_receipts?user_id=eq.${me.id}&select=chat_id,last_read_at"),
        )

        val names = HashMap<String, String>()
        for (i in 0 until users.length()) {
            val row = users.getJSONObject(i)
            names[row.getString("id")] = row.getString("display_name")
        }
        val membersByChat = HashMap<String, MutableList<String>>()
        for (i in 0 until members.length()) {
            val row = members.getJSONObject(i)
            membersByChat.getOrPut(row.getString("chat_id")) { mutableListOf() }
                .add(row.getString("user_id"))
        }
        val receiptsByChat = HashMap<String, String>()
        for (i in 0 until receipts.length()) {
            val row = receipts.getJSONObject(i)
            receiptsByChat[row.getString("chat_id")] = row.getString("last_read_at")
        }
        val messagesByChat = HashMap<String, MutableList<JSONObject>>()
        for (i in 0 until messages.length()) {
            val row = messages.getJSONObject(i)
            messagesByChat.getOrPut(row.getString("chat_id")) { mutableListOf() }.add(row)
        }

        val result = ArrayList<ChatSummary>()
        for (i in 0 until chats.length()) {
            val chat = chats.getJSONObject(i)
            val chatId = chat.getString("id")
            val title = chat.optString("title").takeIf { it.isNotBlank() }
                ?: membersByChat[chatId]
                    ?.firstOrNull { it != me.id }
                    ?.let { names[it] }
                ?: "Chat"

            val chatMessages = messagesByChat[chatId].orEmpty()
            val last = chatMessages.firstOrNull()
            val lastRead = receiptsByChat[chatId]
            val unread = chatMessages.count { message ->
                val fromOther = message.getString("sender_id") != me.id
                val afterRead = lastRead == null ||
                    message.getString("created_at") > lastRead
                fromOther && afterRead
            }
            val snippet = when {
                last == null -> ""
                last.getString("sender_id") == me.id -> "You: " + last.getString("body")
                else -> last.getString("body")
            }
            result += ChatSummary(
                id = chatId,
                title = title,
                snippet = snippet,
                timestamp = last?.getString("created_at") ?: chat.getString("created_at"),
                unread = unread,
            )
        }
        result.sortedByDescending { it.timestamp }
    }

    suspend fun listMessages(chatId: String, me: MessengerUser): List<ChatMessage> =
        withContext(Dispatchers.IO) {
            val rows = JSONArray(
                request(
                    "GET",
                    "/messenger_messages?chat_id=eq.$chatId&select=id,sender_id,body,created_at" +
                        "&order=created_at.asc&limit=300",
                ),
            )
            (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                val senderId = row.getString("sender_id")
                ChatMessage(
                    id = row.getString("id"),
                    senderId = senderId,
                    body = row.getString("body"),
                    createdAt = row.getString("created_at"),
                    outgoing = senderId == me.id,
                )
            }
        }

    suspend fun sendMessage(chatId: String, me: MessengerUser, body: String) =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("chat_id", chatId)
                .put("sender_id", me.id)
                .put("body", body)
            request(
                "POST",
                "/messenger_messages",
                body = payload.toString(),
                prefer = "return=minimal",
            )
            markRead(chatId, me)
        }

    suspend fun markRead(chatId: String, me: MessengerUser) = withContext(Dispatchers.IO) {
        val payload = JSONArray().put(
            JSONObject()
                .put("chat_id", chatId)
                .put("user_id", me.id)
                .put("last_read_at", Instant.now().toString()),
        )
        request(
            "POST",
            "/messenger_receipts?on_conflict=chat_id,user_id",
            body = payload.toString(),
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    private fun chatIds(userId: String): List<String> {
        val rows = JSONArray(
            request("GET", "/messenger_chat_members?user_id=eq.$userId&select=chat_id"),
        )
        return (0 until rows.length()).map { rows.getJSONObject(it).getString("chat_id") }
    }

    private fun JSONObject.toUser() =
        MessengerUser(id = getString("id"), name = getString("display_name"))

    private fun request(
        method: String,
        path: String,
        body: String? = null,
        prefer: String? = null,
    ): String {
        val connection = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("apikey", KEY)
            setRequestProperty("Authorization", "Bearer $KEY")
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
            if (code !in 200..299) throw IOException("Request failed ($code): $text")
            return text
        } finally {
            connection.disconnect()
        }
    }
}
