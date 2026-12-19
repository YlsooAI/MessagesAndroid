package com.yavqo.helloworld

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yavqo.helloworld.update.UpdateManager
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        UpdateManager.init(applicationContext)
        setContent {
            val update by UpdateManager.state.collectAsState()
            MessengerApp(
                update = update,
                onUpdate = UpdateManager::update,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        UpdateManager.checkForUpdate()
    }

    override fun onResume() {
        super.onResume()
        UpdateManager.onForeground()
    }
}

/** Plus Jakarta Sans, the Yavqo brand typeface. */
internal val JakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans_light, FontWeight.Light),
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
)

// Mock data, styled after the reference screens.

private data class Conversation(
    val id: String,
    val name: String,
    val snippet: String,
    val time: String,
    val unread: Int = 0,
    val sparkle: Boolean = false,
)

private data class Bubble(val text: String, val link: String? = null)

private val conversations = listOf(
    Conversation(
        id = "sunlight",
        name = "Sunlight",
        snippet = "Hi! How can I help you?",
        time = "7 Min.",
        sparkle = true,
    ),
    Conversation(
        id = "66245",
        name = "66245",
        snippet = "Um den angeforderten Dienst zu bezahlen, muss dein Guthaben…",
        time = "08:55",
        unread = 17,
    ),
    Conversation(
        id = "chess",
        name = "Chess",
        snippet = "Dein Chess Verifizierungscode ist 307794",
        time = "Fr",
        unread = 2,
    ),
    Conversation(
        id = "gmx",
        name = "GMX",
        snippet = "Ihr Code für die Identitätsprüfung",
        time = "Fr",
    ),
    Conversation(
        id = "google",
        name = "Google",
        snippet = "G-576969 is your Google verification code. Don't share yo…",
        time = "Fr",
    ),
    Conversation(
        id = "stripe",
        name = "Stripe",
        snippet = "Your Stripe verification code is 482913",
        time = "Mi",
    ),
)

private const val ALDI_MESSAGE =
    "Um den angeforderten Dienst zu bezahlen, muss dein Guthaben aufgeladen werden, " +
        "z.B. in der ALDI TALK App oder unter www.meinalditalk.de. Bitte beachte, dass " +
        "Startguthaben nicht für diesen Dienst verwendet werden kann. Dein ALDI TALK Team"

private val chatMessages = listOf(
    Bubble(ALDI_MESSAGE, link = "www.meinalditalk.de"),
    Bubble(ALDI_MESSAGE, link = "www.meinalditalk.de"),
)

private val searchFilters = listOf(
    "Unread" to R.drawable.ic_unread,
    "Known" to R.drawable.ic_known,
    "Unknown" to R.drawable.ic_block,
    "Starred" to R.drawable.ic_star,
    "Images" to R.drawable.ic_image,
    "Videos" to R.drawable.ic_video,
    "Places" to R.drawable.ic_place,
    "Links" to R.drawable.ic_link,
)

@Composable
fun MessengerApp(
    update: UpdateManager.State = UpdateManager.State(),
    onUpdate: () -> Unit = {},
) {
    var searching by remember { mutableStateOf(false) }
    var openChat by remember { mutableStateOf<Conversation?>(null) }

    BackHandler(enabled = searching || openChat != null) {
        if (openChat != null) openChat = null else searching = false
    }

    val chat = openChat
    when {
        chat != null -> ChatScreen(
            conversation = chat,
            onBack = { openChat = null },
        )
        searching -> SearchScreen(onBack = { searching = false })
        else -> InboxScreen(
            update = update,
            onUpdate = onUpdate,
            onSearch = { searching = true },
            onOpenChat = { openChat = it },
        )
    }
}

@Composable
private fun InboxScreen(
    update: UpdateManager.State,
    onUpdate: () -> Unit,
    onSearch: () -> Unit,
    onOpenChat: (Conversation) -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            Spacer(Modifier.height(48.dp))
            Text(
                text = "Messages",
                color = colorResource(R.color.y_ink),
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Light,
                fontSize = 34.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSearch) {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = "Search",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colorResource(R.color.y_blue)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "L",
                        color = Color.White,
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 17.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            AnimatedVisibility(
                visible = update.status != UpdateManager.Status.Idle,
                enter = fadeIn(tween(300)),
                exit = fadeOut(tween(200)),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    UpdateButton(update = update, onClick = onUpdate)
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(colorResource(R.color.y_soft)),
                ) {
                    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 128.dp)) {
                        items(conversations, key = { it.id }) { conversation ->
                            ConversationRow(
                                conversation = conversation,
                                onClick = { onOpenChat(conversation) },
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(colorResource(R.color.y_blue_soft)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_sparkle),
                            contentDescription = "Sparkle",
                            tint = colorResource(R.color.y_blue),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(colorResource(R.color.y_blue)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_chat),
                            contentDescription = "New message",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(conversation: Conversation, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(
                    if (conversation.sparkle) colorResource(R.color.y_blue_soft)
                    else colorResource(R.color.y_avatar),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(
                    if (conversation.sparkle) R.drawable.ic_sparkle else R.drawable.ic_person,
                ),
                contentDescription = null,
                tint = if (conversation.sparkle) colorResource(R.color.y_blue)
                else colorResource(R.color.y_muted),
                modifier = Modifier.size(if (conversation.sparkle) 28.dp else 32.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = conversation.name,
                    color = colorResource(R.color.y_ink),
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = conversation.time,
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = conversation.snippet,
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (conversation.unread > 0) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .heightIn(min = 22.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(colorResource(R.color.y_blue))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = conversation.unread.toString(),
                            color = Color.White,
                            fontFamily = JakartaSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(onBack: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(colorResource(R.color.y_soft))
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "Back",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Search messages",
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 17.sp,
                )
            }
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                searchFilters.chunked(2).forEach { rowFilters ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowFilters.forEach { (label, icon) ->
                            FilterChip(label = label, icon = icon, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(colorResource(R.color.y_soft))
            .clickable { }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = colorResource(R.color.y_blue),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            color = colorResource(R.color.y_ink),
            fontFamily = JakartaSans,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun ChatScreen(conversation: Conversation, onBack: () -> Unit) {
    if (conversation.id == "sunlight") {
        SunlightChatScreen(conversation = conversation, onBack = onBack)
    } else {
        MockChatScreen(conversation = conversation, onBack = onBack)
    }
}

@Composable
private fun MockChatScreen(conversation: Conversation, onBack: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "Back",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colorResource(R.color.y_avatar)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_person),
                        contentDescription = null,
                        tint = colorResource(R.color.y_muted),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = conversation.name,
                    color = colorResource(R.color.y_ink),
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_phone),
                        contentDescription = "Call",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(onClick = { }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = "More",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Yesterday • 09:25",
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(12.dp))
                MessageBubble(chatMessages[0])
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "Sent with Yavqo",
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(26.dp))
                Text(
                    text = "08:55",
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(12.dp))
                MessageBubble(chatMessages[1])
                Spacer(Modifier.height(18.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(colorResource(R.color.y_soft))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add_circle),
                        contentDescription = "Add attachment",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Text message",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_emoji),
                        contentDescription = "Emoji",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_image),
                        contentDescription = "Photo",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(colorResource(R.color.y_blue)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = "Voice message",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

private data class SunlightMessage(val text: String, val fromUser: Boolean)

private fun loadSunlightMessages(context: Context): List<SunlightMessage> {
    val raw = context.getSharedPreferences("sunlight_chat", Context.MODE_PRIVATE)
        .getString("messages", null)
    if (raw != null) {
        val array = runCatching { JSONArray(raw) }.getOrNull()
        if (array != null && array.length() > 0) {
            return (0 until array.length()).mapNotNull { index ->
                val row = array.optJSONObject(index) ?: return@mapNotNull null
                SunlightMessage(row.optString("text"), row.optBoolean("fromUser"))
            }
        }
    }
    return listOf(SunlightMessage("Hi! I'm Sunlight. How can I help you?", false))
}

private fun saveSunlightMessages(context: Context, messages: List<SunlightMessage>) {
    val array = JSONArray()
    messages.forEach { message ->
        array.put(JSONObject().put("text", message.text).put("fromUser", message.fromUser))
    }
    context.getSharedPreferences("sunlight_chat", Context.MODE_PRIVATE)
        .edit()
        .putString("messages", array.toString())
        .apply()
}

@Composable
private fun SunlightChatScreen(conversation: Conversation, onBack: () -> Unit) {
    val context = LocalContext.current
    var messages by remember { mutableStateOf(loadSunlightMessages(context)) }
    LaunchedEffect(messages) { saveSunlightMessages(context, messages) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || sending) return
        input = ""
        error = null
        val history = messages + SunlightMessage(text, true)
        messages = history
        sending = true
        scope.launch {
            try {
                val answer = SunlightApi.reply(history.map { SunlightApi.Turn(it.fromUser, it.text) })
                messages = messages + SunlightMessage(answer, false)
            } catch (e: Exception) {
                error = e.message ?: "Can't reach Sunlight. Check your connection."
            } finally {
                sending = false
            }
        }
    }

    LaunchedEffect(messages.size, sending) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "Back",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colorResource(R.color.y_blue_soft)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sparkle),
                        contentDescription = null,
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = conversation.name,
                    color = colorResource(R.color.y_ink),
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = "More",
                        tint = colorResource(R.color.y_ink),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                messages.forEach { message ->
                    SunlightBubble(message)
                }
                if (sending) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = "Sunlight is typing…",
                            color = colorResource(R.color.y_muted),
                            fontFamily = JakartaSans,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp))
                                .background(colorResource(R.color.y_soft))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
                error?.let { message ->
                    Text(
                        text = message,
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(colorResource(R.color.y_soft))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add_circle),
                        contentDescription = "Add attachment",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (input.isEmpty()) {
                            Text(
                                text = "Text message",
                                color = colorResource(R.color.y_muted),
                                fontFamily = JakartaSans,
                                fontSize = 16.sp,
                            )
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = colorResource(R.color.y_ink),
                                fontFamily = JakartaSans,
                                fontSize = 16.sp,
                            ),
                            cursorBrush = SolidColor(colorResource(R.color.y_blue)),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_emoji),
                        contentDescription = "Emoji",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_image),
                        contentDescription = "Photo",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                val canSend = input.isNotBlank() && !sending
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(
                            if (canSend) colorResource(R.color.y_blue)
                            else colorResource(R.color.y_blue).copy(alpha = 0.5f),
                        )
                        .clickable(enabled = canSend) { send() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_send),
                        contentDescription = "Send",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SunlightBubble(message: SunlightMessage) {
    val shape = if (message.fromUser) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp)
    }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        val textColor = if (message.fromUser) Color.White else colorResource(R.color.y_ink)
        if (message.fromUser) {
            Text(
                text = message.text,
                color = textColor,
                fontFamily = JakartaSans,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(shape)
                    .background(colorResource(R.color.y_blue))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        } else {
            MarkdownText(
                text = message.text,
                color = textColor,
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(shape)
                    .background(colorResource(R.color.y_soft))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun MessageBubble(bubble: Bubble) {
    val ink = colorResource(R.color.y_ink)
    val blue = colorResource(R.color.y_blue)
    val text = buildAnnotatedString {
        val link = bubble.link
        if (link == null || !bubble.text.contains(link)) {
            append(bubble.text)
        } else {
            val parts = bubble.text.split(link)
            parts.forEachIndexed { index, part ->
                append(part)
                if (index < parts.size - 1) {
                    withStyle(SpanStyle(color = blue, textDecoration = TextDecoration.Underline)) {
                        append(link)
                    }
                }
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 40.dp),
    ) {
        Text(
            text = text,
            color = ink,
            fontFamily = JakartaSans,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            modifier = Modifier
                .widthIn(max = 340.dp)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp))
                .background(colorResource(R.color.y_soft))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun UpdateButton(update: UpdateManager.State, onClick: () -> Unit) {
    val label = when (update.status) {
        UpdateManager.Status.Available ->
            stringResource(R.string.update_available, update.version.orEmpty())
        UpdateManager.Status.Downloading ->
            stringResource(R.string.update_downloading, update.progress)
        UpdateManager.Status.Installing ->
            stringResource(R.string.update_installing)
        UpdateManager.Status.Failed ->
            stringResource(R.string.update_retry)
        UpdateManager.Status.Idle -> return
    }

    Button(
        onClick = onClick,
        enabled = !update.isBusy,
        shape = RoundedCornerShape(percent = 50),
        colors = ButtonDefaults.buttonColors(
            containerColor = colorResource(R.color.y_blue),
            contentColor = Color.White,
            disabledContainerColor = colorResource(R.color.y_blue).copy(alpha = 0.55f),
            disabledContentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
        modifier = Modifier.heightIn(min = 44.dp),
    ) {
        Text(
            text = label,
            fontFamily = JakartaSans,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
        )
    }
}

@Preview(name = "Inbox light", showBackground = true)
@Preview(name = "Inbox dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun InboxPreview() {
    InboxScreen(
        update = UpdateManager.State(
            status = UpdateManager.Status.Available,
            version = "0.0.3",
        ),
        onUpdate = {},
        onSearch = {},
        onOpenChat = {},
    )
}

@Preview(name = "Search light", showBackground = true)
@Composable
private fun SearchPreview() {
    SearchScreen(onBack = {})
}

@Preview(name = "Chat light", showBackground = true)
@Preview(name = "Chat dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ChatPreview() {
    ChatScreen(conversation = conversations[1], onBack = {})
}
