package com.yavqo.helloworld

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.yavqo.helloworld.update.UpdateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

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

internal data class Conversation(
    val id: String,
    val name: String,
    val snippet: String,
    val time: String,
    val unread: Int = 0,
    val sparkle: Boolean = false,
)

private val sunlightConversation = Conversation(
    id = "sunlight",
    name = "Sunlight",
    snippet = "Hi! How can I help you?",
    time = "7 Min.",
    sparkle = true,
)

/** Every other chat is a row from the `id_accounts` table. */
private fun YavqoAccount.toConversation() = Conversation(
    id = "account:$id",
    name = name.ifBlank { handle },
    snippet = if (bio.isNotBlank()) bio else "@$handle",
    time = "",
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
    val context = LocalContext.current
    var session by remember { mutableStateOf(YavqoBackend.savedSession(context)) }
    var searching by remember { mutableStateOf(false) }
    var openChat by remember { mutableStateOf<Conversation?>(null) }

    val current = session
    if (current == null) {
        LoginScreen(onSignedIn = { session = it })
        return
    }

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
            email = current.email,
            onSearch = { searching = true },
            onOpenChat = { openChat = it },
            onSignOut = {
                YavqoBackend.signOut(context)
                session = null
            },
        )
    }
}

@Composable
private fun LoginScreen(onSignedIn: (YavqoSession) -> Unit) {
    val context = LocalContext.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val canSubmit = !busy && email.isNotBlank() && password.isNotEmpty()

    fun submit() {
        if (!canSubmit) return
        busy = true
        error = null
        scope.launch {
            try {
                val session = YavqoBackend.signIn(context, email, password)
                onSignedIn(session)
            } catch (e: Exception) {
                error = e.message ?: "Sign in failed. Try again."
            } finally {
                busy = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(colorResource(R.color.y_blue)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_chat),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = "Messages",
                color = colorResource(R.color.y_ink),
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Light,
                fontSize = 34.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Sign in with your Yavqo account",
                color = colorResource(R.color.y_muted),
                fontFamily = JakartaSans,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(28.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(colorResource(R.color.y_soft))
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (email.isEmpty()) {
                    Text(
                        text = "Email",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 16.sp,
                    )
                }
                BasicTextField(
                    value = email,
                    onValueChange = { email = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = colorResource(R.color.y_ink),
                        fontFamily = JakartaSans,
                        fontSize = 16.sp,
                    ),
                    cursorBrush = SolidColor(colorResource(R.color.y_blue)),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(colorResource(R.color.y_soft))
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (password.isEmpty()) {
                    Text(
                        text = "Password",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 16.sp,
                    )
                }
                BasicTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = colorResource(R.color.y_ink),
                        fontFamily = JakartaSans,
                        fontSize = 16.sp,
                    ),
                    cursorBrush = SolidColor(colorResource(R.color.y_blue)),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            error?.let { message ->
                Spacer(Modifier.height(12.dp))
                Text(
                    text = message,
                    color = colorResource(R.color.y_muted),
                    fontFamily = JakartaSans,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { submit() },
                enabled = canSubmit,
                shape = RoundedCornerShape(percent = 50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.y_blue),
                    contentColor = Color.White,
                    disabledContainerColor = colorResource(R.color.y_blue).copy(alpha = 0.5f),
                    disabledContentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = if (busy) "Signing in…" else "Sign in",
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun InboxScreen(
    update: UpdateManager.State,
    onUpdate: () -> Unit,
    email: String,
    onSearch: () -> Unit,
    onOpenChat: (Conversation) -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    var accounts by remember { mutableStateOf<List<YavqoAccount>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var pickerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        try {
            accounts = YavqoBackend.listAccounts(context)
        } catch (e: Exception) {
            error = e.message ?: "Could not load accounts."
        }
        loading = false
    }

    if (pickerOpen) {
        AccountsPickerScreen(
            accounts = accounts,
            loading = loading,
            error = error,
            onRetry = { reloadKey++ },
            onPick = { account ->
                pickerOpen = false
                onOpenChat(account.toConversation())
            },
            onBack = { pickerOpen = false },
        )
        return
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
                        .background(colorResource(R.color.y_blue))
                        .clickable(onClick = onSignOut),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = email.firstOrNull()?.uppercase() ?: "?",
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
                    val rows = listOf(sunlightConversation) + accounts.map { it.toConversation() }
                    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 128.dp)) {
                        items(rows, key = { it.id }) { conversation ->
                            ConversationRow(
                                conversation = conversation,
                                onClick = { onOpenChat(conversation) },
                            )
                        }
                        item(key = "status") {
                            when {
                                loading -> Text(
                                    text = "Loading accounts…",
                                    color = colorResource(R.color.y_muted),
                                    fontFamily = JakartaSans,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                )
                                error != null -> Column(
                                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = error.orEmpty(),
                                        color = colorResource(R.color.y_muted),
                                        fontFamily = JakartaSans,
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Retry",
                                        color = colorResource(R.color.y_blue),
                                        fontFamily = JakartaSans,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 15.sp,
                                        modifier = Modifier.clickable { reloadKey++ },
                                    )
                                }
                                accounts.isEmpty() -> Text(
                                    text = "No accounts yet",
                                    color = colorResource(R.color.y_muted),
                                    fontFamily = JakartaSans,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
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
                            .clickable { pickerOpen = true },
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
private fun AccountsPickerScreen(
    accounts: List<YavqoAccount>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onPick: (YavqoAccount) -> Unit,
    onBack: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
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
                Text(
                    text = "New message",
                    color = colorResource(R.color.y_ink),
                    fontFamily = JakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 20.sp,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(colorResource(R.color.y_soft)),
            ) {
                when {
                    loading -> Text(
                        text = "Loading accounts…",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                    error != null -> Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = error,
                            color = colorResource(R.color.y_muted),
                            fontFamily = JakartaSans,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Retry",
                            color = colorResource(R.color.y_blue),
                            fontFamily = JakartaSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            modifier = Modifier.clickable(onClick = onRetry),
                        )
                    }
                    accounts.isEmpty() -> Text(
                        text = "No accounts yet",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                    else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(accounts, key = { it.id }) { account ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(account) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(colorResource(R.color.y_avatar)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = account.name.firstOrNull()?.uppercase() ?: "?",
                                        color = colorResource(R.color.y_muted),
                                        fontFamily = JakartaSans,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 18.sp,
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = account.name,
                                        color = colorResource(R.color.y_ink),
                                        fontFamily = JakartaSans,
                                        fontSize = 17.sp,
                                    )
                                    Text(
                                        text = "@" + account.handle,
                                        color = colorResource(R.color.y_muted),
                                        fontFamily = JakartaSans,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        }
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
        AccountChatScreen(conversation = conversation, onBack = onBack)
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
    var callOpen by remember { mutableStateOf(false) }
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

    if (callOpen) {
        SunlightCallScreen(
            conversation = conversation,
            onClose = { added ->
                if (added.isNotEmpty()) messages = messages + added
                callOpen = false
                error = null
            },
        )
        return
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
                IconButton(onClick = { callOpen = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_phone),
                        contentDescription = "Call Sunlight",
                        tint = colorResource(R.color.y_blue),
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
private fun SunlightCallScreen(
    conversation: Conversation,
    onClose: (List<SunlightMessage>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf("Connecting…") }
    var connected by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lines by remember { mutableStateOf<List<SunlightMessage>>(emptyList()) }
    var call by remember { mutableStateOf<SunlightCall?>(null) }
    var userOpen by remember { mutableStateOf(false) }
    var assistantOpen by remember { mutableStateOf(false) }
    var cameraOn by remember { mutableStateOf(false) }
    var frontCamera by remember { mutableStateOf(false) }
    var sharingScreen by remember { mutableStateOf(false) }
    var cameraShare by remember { mutableStateOf<CameraShare?>(null) }
    val scrollState = rememberScrollState()

    fun stopCamera() {
        cameraShare?.stop()
        cameraShare = null
        cameraOn = false
    }

    fun stopScreen() {
        ScreenShareSink.onFrame = null
        ScreenShareSink.onStopped = null
        ScreenShareService.stop(context)
        sharingScreen = false
    }

    fun startCamera(front: Boolean) {
        stopScreen()
        stopCamera()
        frontCamera = front
        val c = CameraShare(
            context = context.applicationContext,
            onFrame = { frame -> call?.sendVideo(frame) },
            onError = { message ->
                scope.launch {
                    error = message
                    cameraOn = false
                }
            },
        )
        cameraShare = c
        c.start(front)
        cameraOn = true
    }

    fun close() {
        stopCamera()
        stopScreen()
        call?.stop()
        call = null
        onClose(lines)
    }

    fun start() {
        error = null
        phase = "Connecting…"
        connected = false
        val c = SunlightCall(BuildConfig.GEMINI_API_KEY) { event ->
            scope.launch {
                when (event) {
                    is CallEvent.Ready -> {
                        connected = true
                        phase = "Listening…"
                    }
                    is CallEvent.Phase -> {
                        if (connected) {
                            phase = when (event.phase) {
                                CallPhase.Connecting -> "Connecting…"
                                CallPhase.Listening -> "Listening…"
                                CallPhase.Thinking -> "Sunlight is thinking…"
                                CallPhase.Speaking -> "Sunlight is speaking…"
                            }
                        }
                        if (event.phase == CallPhase.Speaking) userOpen = false
                        else if (event.phase != CallPhase.Connecting) {
                            userOpen = false
                            assistantOpen = false
                        }
                    }
                    is CallEvent.UserText -> {
                        val last = lines.lastOrNull()
                        if (last != null && last.fromUser && userOpen) {
                            lines = lines.dropLast(1) + SunlightMessage(last.text + event.text, true)
                        } else {
                            lines = lines + SunlightMessage(event.text, true)
                            userOpen = true
                            assistantOpen = false
                        }
                    }
                    is CallEvent.SunlightText -> {
                        val last = lines.lastOrNull()
                        if (last != null && !last.fromUser && assistantOpen) {
                            lines = lines.dropLast(1) + SunlightMessage(last.text + event.text, false)
                        } else {
                            lines = lines + SunlightMessage(event.text, false)
                            assistantOpen = true
                            userOpen = false
                        }
                    }
                    is CallEvent.Error -> {
                        error = event.message
                        phase = "Call ended"
                    }
                    is CallEvent.Ended -> {
                        if (error == null) phase = "Call ended"
                        stopCamera()
                        stopScreen()
                    }
                }
            }
        }
        call = c
        c.start()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) start() else error = "Microphone permission is needed for a call."
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            start()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var pendingCameraFront by remember { mutableStateOf(false) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startCamera(pendingCameraFront)
        else error = "Camera permission is needed to share the camera."
    }
    val screenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            stopCamera()
            ScreenShareSink.onFrame = { frame -> call?.sendVideo(frame) }
            ScreenShareSink.onStopped = {
                scope.launch {
                    sharingScreen = false
                    ScreenShareSink.onFrame = null
                    ScreenShareSink.onStopped = null
                }
            }
            ScreenShareService.start(context, result.resultCode, data)
            sharingScreen = true
        }
    }

    fun toggleCamera() {
        if (cameraOn) {
            stopCamera()
        } else {
            pendingCameraFront = frontCamera
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                startCamera(frontCamera)
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    fun toggleScreen() {
        if (sharingScreen) {
            stopScreen()
        } else {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            if (manager == null) {
                error = "Screen sharing is not available on this phone."
            } else {
                runCatching { screenLauncher.launch(manager.createScreenCaptureIntent()) }
                    .onFailure { error = "Screen sharing is not available on this phone." }
            }
        }
    }

    fun flipCamera() {
        val c = cameraShare ?: return
        c.flip()
        frontCamera = c.isFront
    }

    val latestCall by rememberUpdatedState(call)
    DisposableEffect(Unit) {
        onDispose {
            latestCall?.stop()
            cameraShare?.stop()
            ScreenShareSink.onFrame = null
            ScreenShareSink.onStopped = null
            ScreenShareService.stop(context)
        }
    }
    BackHandler(enabled = true) { close() }

    LaunchedEffect(lines.size, phase) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colorResource(R.color.y_canvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(colorResource(R.color.y_blue_soft)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_sparkle),
                    contentDescription = null,
                    tint = colorResource(R.color.y_blue),
                    modifier = Modifier.size(44.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = conversation.name,
                color = colorResource(R.color.y_ink),
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Medium,
                fontSize = 26.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = phase,
                color = colorResource(R.color.y_muted),
                fontFamily = JakartaSans,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(18.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                lines.forEach { line -> SunlightBubble(line) }
                error?.let { message ->
                    Text(
                        text = message,
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallOptionButton(
                    icon = R.drawable.ic_camera,
                    label = if (cameraOn) "Camera on" else "Camera",
                    active = cameraOn,
                    enabled = connected,
                    onClick = { toggleCamera() },
                )
                CallOptionButton(
                    icon = R.drawable.ic_flip_camera,
                    label = if (frontCamera) "Front" else "Back",
                    active = false,
                    enabled = cameraOn,
                    onClick = { flipCamera() },
                )
                CallOptionButton(
                    icon = R.drawable.ic_screen_share,
                    label = if (sharingScreen) "Screen on" else "Share screen",
                    active = sharingScreen,
                    enabled = connected,
                    onClick = { toggleScreen() },
                )
            }
            Box(
                modifier = Modifier
                    .padding(top = 20.dp, bottom = 24.dp)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE5484D))
                    .clickable { close() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_phone),
                    contentDescription = "End call",
                    tint = Color.White,
                    modifier = Modifier
                        .size(28.dp)
                        .rotate(135f),
                )
            }
        }
    }
}

@Composable
private fun CallOptionButton(
    @DrawableRes icon: Int,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = when {
        !enabled -> colorResource(R.color.y_muted).copy(alpha = 0.5f)
        active -> Color.White
        else -> colorResource(R.color.y_blue)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(
                    when {
                        active -> colorResource(R.color.y_blue)
                        else -> colorResource(R.color.y_blue_soft).copy(alpha = if (enabled) 1f else 0.5f)
                    },
                )
                .clickable(enabled = enabled) { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            color = colorResource(R.color.y_muted),
            fontFamily = JakartaSans,
            fontSize = 12.sp,
        )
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
        email = "user@yavqo.com",
        onSearch = {},
        onOpenChat = {},
        onSignOut = {},
    )
}

@Preview(name = "Login light", showBackground = true)
@Composable
private fun LoginPreview() {
    LoginScreen(onSignedIn = {})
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
    ChatScreen(conversation = sunlightConversation, onBack = {})
}
