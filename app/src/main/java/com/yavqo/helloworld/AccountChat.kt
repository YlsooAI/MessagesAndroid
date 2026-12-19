package com.yavqo.helloworld

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.util.UUID

private fun formatVoiceTime(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
internal fun AccountChatScreen(conversation: Conversation, onBack: () -> Unit) {
    val context = LocalContext.current
    val otherId = conversation.id.removePrefix("account:")

    var me by remember { mutableStateOf<YavqoAccount?>(null) }
    var messages by remember { mutableStateOf<List<DirectMessage>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshTick by remember { mutableStateOf(0) }
    var peerTyping by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableStateOf(0) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordFile by remember { mutableStateOf<File?>(null) }
    var recordStart by remember { mutableStateOf(0L) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var lastTypingSent by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    suspend fun reload(showSpinner: Boolean, silent: Boolean) {
        if (showSpinner) loading = true
        try {
            val myAccount = me ?: YavqoBackend.myAccount(context).also { me = it }
            if (myAccount == null) {
                messages = emptyList()
                if (!silent) error = null
                loading = false
                return
            }
            var list = YavqoBackend.listDirectMessages(context, myAccount.id, otherId)
            if (list.any { it.recipientId == myAccount.id && it.readAt == null }) {
                YavqoBackend.markRead(context, myAccount.id, otherId)
                val now = Instant.now().toString()
                list = list.map { message ->
                    if (message.recipientId == myAccount.id && message.readAt == null) {
                        message.copy(readAt = now)
                    } else {
                        message
                    }
                }
            }
            messages = list
            peerTyping = YavqoBackend.isPeerTyping(context, myAccount.id, otherId)
            if (!silent) error = null
        } catch (e: Exception) {
            if (!silent) error = e.message ?: "Could not load messages."
        }
        loading = false
    }

    LaunchedEffect(reloadKey) { reload(showSpinner = true, silent = false) }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) reload(showSpinner = false, silent = true) }

    // Live updates through Supabase Realtime, with a slow poll as a safety net.
    LaunchedEffect(Unit) {
        val token = YavqoBackend.savedSession(context)?.accessToken ?: return@LaunchedEffect
        coroutineScope {
            launch {
                realtimeUpdates(token) {
                    scope.launch { refreshTick++ }
                }
            }
            launch {
                while (true) {
                    delay(15_000)
                    refreshTick++
                }
            }
        }
    }

    LaunchedEffect(messages.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { player?.stop() }
            runCatching { player?.release() }
        }
    }

    LaunchedEffect(recording) {
        while (recording) {
            recordSeconds = ((System.currentTimeMillis() - recordStart) / 1000).toInt()
            delay(200)
        }
    }

    fun send() {
        val text = input.trim()
        val myId = me?.id ?: return
        if (text.isEmpty() || sending) return
        sending = true
        error = null
        val editTarget = editingId
        scope.launch {
            try {
                if (editTarget != null) {
                    YavqoBackend.editDirectMessage(context, editTarget, text)
                    editingId = null
                } else {
                    YavqoBackend.sendDirectMessage(context, myId, otherId, text)
                }
                input = ""
                reload(showSpinner = false, silent = true)
            } catch (e: Exception) {
                error = e.message ?: "Could not send the message."
                if (input.isBlank()) input = text
            } finally {
                sending = false
            }
        }
    }

    fun deleteMessage(messageId: String) {
        error = null
        scope.launch {
            try {
                YavqoBackend.deleteDirectMessage(context, messageId)
                if (editingId == messageId) {
                    editingId = null
                    input = ""
                }
                reload(showSpinner = false, silent = true)
            } catch (e: Exception) {
                error = e.message ?: "Could not delete the message."
            }
        }
    }

    fun startRecording() {
        error = null
        val dir = File(context.filesDir, "voice").apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + ".m4a")
        try {
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64000)
            r.setAudioSamplingRate(44100)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            recordFile = file
            recordStart = System.currentTimeMillis()
            recordSeconds = 0
            recording = true
        } catch (e: Exception) {
            error = "Can't start recording."
            runCatching { file.delete() }
        }
    }

    fun stopRecording(save: Boolean) {
        val r = recorder ?: return
        val file = recordFile
        val duration = System.currentTimeMillis() - recordStart
        recording = false
        recorder = null
        recordFile = null
        runCatching { r.stop() }
        runCatching { r.release() }
        val myId = me?.id
        if (save && myId != null && file != null && file.exists() && duration >= 500) {
            error = null
            scope.launch {
                uploading = true
                try {
                    val path = YavqoBackend.uploadVoice(context, myId, file)
                    YavqoBackend.sendVoiceMessage(context, myId, otherId, path, duration)
                    runCatching { file.delete() }
                    reload(showSpinner = false, silent = true)
                } catch (e: Exception) {
                    error = e.message ?: "Could not send the voice message."
                } finally {
                    uploading = false
                }
            }
        } else if (file != null) {
            runCatching { file.delete() }
        }
    }

    fun togglePlay(messageId: String, path: String) {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        if (playingId == messageId) {
            playingId = null
            return
        }
        playingId = null
        try {
            val p = MediaPlayer()
            p.setDataSource(path)
            p.prepare()
            p.setOnCompletionListener {
                runCatching { it.release() }
                if (player === it) player = null
                playingId = null
            }
            p.start()
            player = p
            playingId = messageId
        } catch (e: Exception) {
            error = "Can't play this voice message."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startRecording()
        else error = "Microphone permission is needed to record."
    }

    fun onMicClick() {
        if (recording) {
            stopRecording(save = true)
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val myId = me?.id
    val canSend = myId != null && input.isNotBlank() && !sending && !recording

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
                IconButton(onClick = {
                    if (recording) stopRecording(save = false)
                    onBack()
                }) {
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
                    Text(
                        text = conversation.name.firstOrNull()?.uppercase() ?: "?",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = conversation.name,
                        color = colorResource(R.color.y_ink),
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 20.sp,
                    )
                    if (peerTyping) {
                        Text(
                            text = "typing…",
                            color = colorResource(R.color.y_blue),
                            fontFamily = JakartaSans,
                            fontSize = 13.sp,
                        )
                    }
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
                if (loading) {
                    Text(
                        text = "Loading messages…",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                } else if (me == null && error == null) {
                    Text(
                        text = "Your Yavqo account has no profile in id_accounts yet.",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                } else {
                    if (messages.isEmpty()) {
                        Text(
                            text = "No messages yet. Say hi.",
                            color = colorResource(R.color.y_muted),
                            fontFamily = JakartaSans,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        )
                    }
                    messages.forEach { message ->
                        val mine = message.senderId == myId
                        if (message.kind == "voice") {
                            VoiceBubble(
                                message = message,
                                mine = mine,
                                playing = playingId == message.id,
                                onPlay = { path -> togglePlay(message.id, path) },
                            )
                        } else {
                            ChatBubble(
                                text = message.body,
                                mine = mine,
                                edited = message.editedAt != null,
                            )
                        }
                        if (mine) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (message.readAt != null) "Read" else "Sent",
                                    color = colorResource(R.color.y_muted),
                                    fontFamily = JakartaSans,
                                    fontSize = 12.sp,
                                )
                                if (message.kind == "text") {
                                    Text(
                                        text = "  ·  Edit",
                                        color = colorResource(R.color.y_blue),
                                        fontFamily = JakartaSans,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            editingId = message.id
                                            input = message.body
                                        },
                                    )
                                }
                                Text(
                                    text = "  ·  Delete",
                                    color = colorResource(R.color.y_blue),
                                    fontFamily = JakartaSans,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable { deleteMessage(message.id) },
                                )
                            }
                        }
                    }
                }
                if (uploading) {
                    Text(
                        text = "Sending voice message…",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                    if (loading.not()) {
                        Text(
                            text = "Retry",
                            color = colorResource(R.color.y_blue),
                            fontFamily = JakartaSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .clickable { reloadKey++ },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            if (editingId != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Editing message",
                        color = colorResource(R.color.y_muted),
                        fontFamily = JakartaSans,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Cancel",
                        color = colorResource(R.color.y_blue),
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable {
                            editingId = null
                            input = ""
                        },
                    )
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
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(colorResource(R.color.y_soft))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(if (recording) R.drawable.ic_stop else R.drawable.ic_mic),
                        contentDescription = if (recording) "Stop recording" else "Voice message",
                        tint = colorResource(R.color.y_blue),
                        modifier = Modifier
                            .size(24.dp)
                            .clickable { onMicClick() },
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (input.isEmpty() || recording) {
                            Text(
                                text = when {
                                    recording -> "Recording… " + formatVoiceTime(recordSeconds) + " · tap to stop"
                                    editingId != null -> "Edit message"
                                    else -> "Text message"
                                },
                                color = if (recording) colorResource(R.color.y_blue)
                                else colorResource(R.color.y_muted),
                                fontFamily = JakartaSans,
                                fontSize = 16.sp,
                            )
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { value ->
                                input = value
                                val currentId = me?.id
                                if (currentId != null && !recording) {
                                    val now = System.currentTimeMillis()
                                    if (value.isNotBlank() && now - lastTypingSent > 2000) {
                                        lastTypingSent = now
                                        scope.launch {
                                            runCatching { YavqoBackend.setTyping(context, currentId, otherId) }
                                        }
                                    }
                                }
                            },
                            singleLine = true,
                            enabled = !recording,
                            textStyle = TextStyle(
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
                }
                Spacer(Modifier.width(10.dp))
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
private fun ChatBubble(text: String, mine: Boolean, edited: Boolean) {
    val shape = if (mine) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp)
    }
    val textColor = if (mine) Color.White else colorResource(R.color.y_ink)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(shape)
                .background(if (mine) colorResource(R.color.y_blue) else colorResource(R.color.y_soft))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = text,
                color = textColor,
                fontFamily = JakartaSans,
                fontSize = 16.sp,
                lineHeight = 24.sp,
            )
            if (edited) {
                Text(
                    text = "edited",
                    color = textColor.copy(alpha = 0.7f),
                    fontFamily = JakartaSans,
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

@Composable
private fun VoiceBubble(
    message: DirectMessage,
    mine: Boolean,
    playing: Boolean,
    onPlay: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var localPath by remember(message.id) { mutableStateOf<String?>(null) }
    var loadError by remember(message.id) { mutableStateOf(false) }

    LaunchedEffect(message.id) {
        runCatching {
            YavqoBackend.downloadVoice(
                context,
                message.body,
                File(context.cacheDir, "voice_" + message.id + ".m4a"),
            )
        }.onSuccess { localPath = it }.onFailure { loadError = true }
    }

    val shape = if (mine) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp)
    }
    val foreground = if (mine) Color.White else colorResource(R.color.y_ink)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .clip(shape)
                .background(if (mine) colorResource(R.color.y_blue) else colorResource(R.color.y_soft))
                .clickable(enabled = localPath != null) {
                    localPath?.let(onPlay)
                    if (loadError) {
                        loadError = false
                        scope.launch {
                            runCatching {
                                YavqoBackend.downloadVoice(
                                    context,
                                    message.body,
                                    File(context.cacheDir, "voice_" + message.id + ".m4a"),
                                )
                            }.onSuccess { localPath = it }.onFailure { loadError = true }
                        }
                    }
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (playing) "Pause" else "Play",
                tint = foreground,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Icon(
                painter = painterResource(R.drawable.ic_mic),
                contentDescription = null,
                tint = foreground.copy(alpha = 0.8f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (loadError) "Tap to retry" else formatVoiceTime((message.durationMs / 1000).toInt()),
                color = foreground,
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
            )
        }
    }
}
