package com.yavqo.helloworld

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yavqo.helloworld.messenger.ChatMessage
import com.yavqo.helloworld.messenger.ChatSummary
import com.yavqo.helloworld.messenger.MessengerApi
import com.yavqo.helloworld.messenger.MessengerUser
import com.yavqo.helloworld.update.UpdateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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
private val JakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans_light, FontWeight.Light),
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
)

private data class OpenChat(val id: String, val title: String)

private data class UserSummary(val id: String, val name: String)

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
    val context = LocalContext.current
    var me by remember { mutableStateOf<MessengerUser?>(null) }
    var startError by remember { mutableStateOf<String?>(null) }
    var startAttempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(startAttempt) {
        startError = null
        try {
            me = MessengerApi.ensureUser(context)
        } catch (error: Exception) {
            startError = "Can't reach messages. Check your connection."
        }
    }

    var searching by remember { mutableStateOf(false) }
    var openChat by remember { mutableStateOf<OpenChat?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    BackHandler(enabled = searching || openChat != null) {
        if (openChat != null) {
            openChat = null
            refreshTick++
        } else {
            searching = false
        }
    }

    val user = me
    val chat = openChat
    when {
        user == null -> StartScreen(
            error = startError,
            onRetry = { startAttempt++ },
        )
        chat != null -> ChatScreen(
            chatId = chat.id,
            title = chat.title,
            me = user,
            onBack = {
                openChat = null
                refreshTick++
            },
        )
        searching -> SearchScreen(
            me = user,
            onBack = { searching = false },
            onOpenChat = { id, title ->
                searching = false
                openChat = OpenChat(id, title)
            },
        )
        else -> InboxScreen(
            me = user,
            refreshKey = refreshTick,
            update = update,
            onUpdate = onUpdate,
            onSearch = { searching = true },
            onOpenChat = { id, title -> openChat = OpenChat(id, title) },
        )
    }
}

@Composable
private fun StartScreen(error: String?, onRetry: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Messages",
                color = colorResource(R.color.y_ink),
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Light,
                fontSize = 34.sp,
            )
            if (error != null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = error,
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.y_blue),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(text = "Try again", fontFamily = JakartaSans, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun InboxScreen(
    me: MessengerUser,
    refreshKey: Int,
    update: UpdateManager.State,
    onUpdate: () -> Unit,
    onSearch: () -> Unit,
    onOpenChat: (id: String, title: String) -> Unit,
) {
    var chats by remember { mutableStateOf<List<ChatSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showNewChat by remember { mutableStateOf(false) }

    LaunchedEffect(me.id, refreshKey) {
        while (true) {
            try {
                chats = MessengerApi.listConversations(me)
                error = null
            } catch (e: Exception) {
                error = "Can't load conversations"
            }
            loading = false
            delay(3000)
        }
    }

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
                        text = me.name.firstOrNull()?.uppercase() ?: "Y",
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
                    if (chats.isEmpty() && !loading) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = if (error != null) error.orEmpty() else "No messages yet",
                                color = colorResource(R.color.y_ink),
                                fontFamily = JakartaSans,
                                fontSize = 17.sp,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tap the blue button to start a chat.",
                                color = colorResource(R.color.y_muted),
                                fontFamily = JakartaSans,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 128.dp)) {
                            items(chats, key = { it.id }) { chat ->
                                ConversationRow(
                                    title = chat.title,
                                    snippet = chat.snippet.ifBlank { "Say hi" },
                                    time = formatConversationTime(chat.timestamp),
                                    unread = chat.unread,
                                    onClick = { onOpenChat(chat.id, chat.title) },
                                )
                            }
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
                            .background(colorResource(R.color.y_blue))
                            .clickable { showNewChat = true },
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

    if (showNewChat) {
        NewChatDialog(
            me = me,
            onDismiss = { showNewChat = false },
            onOpenChat = { id, title ->
                showNewChat = false
                onOpenChat(id, title)
            },
        )
    }
}

@Composable
private fun ConversationRow(
    title: String,
    snippet: String,
    time: String,
    unread: Int,
    onClick: () -> Unit,
) {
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
                .background(colorResource(R.color.y_avatar)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title.firstOrNull()?.uppercase() ?: "?",
                color = colorResource(R.color.y_ink),
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Medium,
                fontSize = 22.sp,
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = colorResource(R.color.y_ink),
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Normal,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = time,
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = snippet,
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (unread > 0) {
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
                            text = unread.toString(),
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
private fun NewChatDialog(
    me: MessengerUser,
    onDismiss: () -> Unit,
    onOpenChat: (id: String, title: String) -> Unit,
) {
    var users by remember { mutableStateOf<List<UserSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            users = MessengerApi.listOtherUsers(me).map { UserSummary(it.id, it.name) }
        } catch (e: Exception) {
            error = "Can't load contacts"
        }
        loading = false
    }

    fun openWith(user: MessengerUser) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val chatId = MessengerApi.startDirectChat(me, user)
                onOpenChat(chatId, user.name)
            } catch (e: Exception) {
                error = "Can't start chat"
                busy = false
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colorResource(R.color.y_canvas),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "New chat",
                    color = colorResource(R.color.y_ink),
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                )
                Spacer(Modifier.height(12.dp))
                if (loading) {
                    Text(
                        text = "Loading…",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 15.sp,
                    )
                } else if (users.isNotEmpty()) {
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(users, key = { it.id }) { user ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { openWith(MessengerUser(user.id, user.name)) }
                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(colorResource(R.color.y_avatar)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = user.name.firstOrNull()?.uppercase() ?: "?",
                                        color = colorResource(R.color.y_ink),
                                        fontFamily = JakartaSans,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 16.sp,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = user.name,
                                    color = colorResource(R.color.y_ink),
                                    fontFamily = JakartaSans,
                                    fontSize = 16.sp,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Or add a contact",
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(colorResource(R.color.y_soft))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (newName.isEmpty()) {
                            Text(
                                text = "Name",
                                color = colorResource(R.color.y_muted),
                                fontFamily = JakartaSans,
                                fontSize = 15.sp,
                            )
                        }
                        BasicTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = colorResource(R.color.y_ink),
                                fontFamily = JakartaSans,
                                fontSize = 15.sp,
                            ),
                            cursorBrush = SolidColor(colorResource(R.color.y_blue)),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            val name = newName.trim()
                            if (name.isEmpty() || busy) return@Button
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    val contact = MessengerApi.createContact(name)
                                    users = users + UserSummary(contact.id, contact.name)
                                    newName = ""
                                    busy = false
                                } catch (e: Exception) {
                                    error = "Can't add contact"
                                    busy = false
                                }
                            }
                        },
                        enabled = newName.isNotBlank() && !busy,
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorResource(R.color.y_blue),
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(text = "Add", fontFamily = JakartaSans, fontSize = 14.sp)
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = error.orEmpty(),
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        text = "Close",
                        color = colorResource(R.color.y_blue),
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { if (!busy) onDismiss() }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(
    me: MessengerUser,
    onBack: () -> Unit,
    onOpenChat: (id: String, title: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var chats by remember { mutableStateOf<List<ChatSummary>>(emptyList()) }

    LaunchedEffect(me.id) {
        try {
            chats = MessengerApi.listConversations(me)
        } catch (e: Exception) {
            chats = emptyList()
        }
    }

    val matches = if (query.isBlank()) emptyList() else chats.filter {
        it.title.contains(query, ignoreCase = true) || it.snippet.contains(query, ignoreCase = true)
    }
    val ink = colorResource(R.color.y_ink)
    val muted = colorResource(R.color.y_muted)
    val blue = colorResource(R.color.y_blue)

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
                        tint = ink,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search messages",
                            color = muted,
                            fontFamily = JakartaSans,
                            fontSize = 17.sp,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = ink,
                            fontFamily = JakartaSans,
                            fontSize = 17.sp,
                        ),
                        cursorBrush = SolidColor(blue),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.width(8.dp))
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
            if (matches.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(matches, key = { it.id }) { chat ->
                        ConversationRow(
                            title = chat.title,
                            snippet = chat.snippet.ifBlank { "Say hi" },
                            time = formatConversationTime(chat.timestamp),
                            unread = chat.unread,
                            onClick = { onOpenChat(chat.id, chat.title) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(
    icon: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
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

private sealed interface ChatRow {
    data class Day(val label: String) : ChatRow
    data class Bubble(val message: ChatMessage) : ChatRow
}

@Composable
private fun ChatScreen(
    chatId: String,
    title: String,
    me: MessengerUser,
    onBack: () -> Unit,
) {
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(chatId) {
        while (true) {
            try {
                messages = MessengerApi.listMessages(chatId, me)
                error = null
                MessengerApi.markRead(chatId, me)
            } catch (e: Exception) {
                error = "Can't reach messages"
            }
            delay(2000)
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || sending) return
        sending = true
        draft = ""
        scope.launch {
            try {
                MessengerApi.sendMessage(chatId, me, text)
                messages = MessengerApi.listMessages(chatId, me)
                error = null
            } catch (e: Exception) {
                draft = text
                error = "Message not sent"
            }
            sending = false
        }
    }

    val rows = buildChatRows(messages)
    val ink = colorResource(R.color.y_ink)
    val muted = colorResource(R.color.y_muted)
    val blue = colorResource(R.color.y_blue)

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
                        tint = ink,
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
                    Text(
                        text = title.firstOrNull()?.uppercase() ?: "?",
                        color = ink,
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = ink,
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (error != null) {
                        Text(
                            text = error.orEmpty(),
                            color = muted,
                            fontFamily = JakartaSans,
                            fontSize = 12.sp,
                        )
                    }
                }
                IconButton(onClick = { }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_phone),
                        contentDescription = "Call",
                        tint = ink,
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(onClick = { }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = "More",
                        tint = ink,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (messages.isEmpty()) {
                    item {
                        Text(
                            text = "No messages yet. Say hi!",
                            color = muted,
                            fontFamily = JakartaSans,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                        )
                    }
                }
                items(rows) { row ->
                    when (row) {
                        is ChatRow.Day -> Text(
                            text = row.label,
                            color = muted,
                            fontFamily = JakartaSans,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        )
                        is ChatRow.Bubble -> MessageBubble(row.message)
                    }
                }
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
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(colorResource(R.color.y_soft))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add_circle),
                        contentDescription = "Add attachment",
                        tint = blue,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                        if (draft.isEmpty()) {
                            Text(
                                text = "Text message",
                                color = muted,
                                fontFamily = JakartaSans,
                                fontSize = 16.sp,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            textStyle = TextStyle(
                                color = ink,
                                fontFamily = JakartaSans,
                                fontSize = 16.sp,
                            ),
                            cursorBrush = SolidColor(blue),
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_emoji),
                        contentDescription = "Emoji",
                        tint = blue,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_image),
                        contentDescription = "Photo",
                        tint = blue,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                val canSend = draft.isNotBlank() && !sending
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(if (canSend) blue else blue.copy(alpha = 0.55f))
                        .clickable { send() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(
                            if (draft.isNotBlank()) R.drawable.ic_send else R.drawable.ic_mic,
                        ),
                        contentDescription = if (draft.isNotBlank()) "Send" else "Voice message",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

private fun buildChatRows(messages: List<ChatMessage>): List<ChatRow> {
    val rows = ArrayList<ChatRow>()
    var lastDay: LocalDate? = null
    for (message in messages) {
        val day = parseDay(message.createdAt)
        if (day != null && day != lastDay) {
            rows += ChatRow.Day("${dayName(day)} • ${clock(message.createdAt)}")
            lastDay = day
        }
        rows += ChatRow.Bubble(message)
    }
    return rows
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    val outgoing = message.outgoing
    val bubbleColor = if (outgoing) colorResource(R.color.y_blue) else colorResource(R.color.y_soft)
    val textColor = if (outgoing) Color.White else colorResource(R.color.y_ink)
    val shape = if (outgoing) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomEnd = 20.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp)
    }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Text(
            text = message.body,
            color = textColor,
            fontFamily = JakartaSans,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(shape)
                .background(bubbleColor)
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

private fun parseInstant(iso: String): OffsetDateTime? =
    try {
        OffsetDateTime.parse(iso)
    } catch (error: Exception) {
        null
    }

private fun parseDay(iso: String): LocalDate? =
    parseInstant(iso)?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate()

private fun clock(iso: String): String =
    parseInstant(iso)
        ?.atZoneSameInstant(ZoneId.systemDefault())
        ?.format(DateTimeFormatter.ofPattern("HH:mm"))
        ?: ""

private fun dayName(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
    }
}

private fun formatConversationTime(iso: String): String {
    val zoned = parseInstant(iso)?.atZoneSameInstant(ZoneId.systemDefault()) ?: return ""
    val day = zoned.toLocalDate()
    val today = LocalDate.now()
    return when {
        day == today -> zoned.format(DateTimeFormatter.ofPattern("HH:mm"))
        day == today.minusDays(1) -> "Yesterday"
        day > today.minusDays(7) -> zoned.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
        else -> zoned.format(DateTimeFormatter.ofPattern("dd.MM.", Locale.getDefault()))
    }
}

@Preview(name = "Start light", showBackground = true)
@Preview(name = "Start dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StartPreview() {
    StartScreen(error = null, onRetry = {})
}
