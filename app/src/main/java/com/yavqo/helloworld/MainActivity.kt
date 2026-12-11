package com.yavqo.helloworld

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yavqo.helloworld.update.UpdateManager

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        UpdateManager.init(applicationContext)
        setContent {
            val update by UpdateManager.state.collectAsState()
            HelloWorldScreen(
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

/** A 24dp message bubble with a smaller corner on the side the tail would sit. */
private val MessageShape = RoundedCornerShape(
    topStart = 24.dp,
    topEnd = 24.dp,
    bottomEnd = 24.dp,
    bottomStart = 8.dp,
)

@Composable
fun HelloWorldScreen(
    modifier: Modifier = Modifier,
    update: UpdateManager.State = UpdateManager.State(),
    onUpdate: () -> Unit = {},
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = colorResource(R.color.y_canvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.greeting),
                color = colorResource(R.color.y_ink),
                fontFamily = JakartaSans,
                fontWeight = FontWeight.Light,
                fontSize = 32.sp,
                lineHeight = 40.sp,
                modifier = Modifier
                    .background(
                        color = colorResource(R.color.y_soft),
                        shape = MessageShape,
                    )
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            )

            AnimatedVisibility(
                visible = update.status != UpdateManager.Status.Idle,
                enter = fadeIn(tween(300)),
                exit = fadeOut(tween(200)),
            ) {
                Box(modifier = Modifier.padding(top = 24.dp)) {
                    UpdateButton(update = update, onClick = onUpdate)
                }
            }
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
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            letterSpacing = (-0.14).sp,
        )
    }
}

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HelloWorldScreenPreview() {
    HelloWorldScreen()
}

@Preview(name = "Update available", showBackground = true)
@Composable
private fun UpdateAvailablePreview() {
    HelloWorldScreen(
        update = UpdateManager.State(
            status = UpdateManager.Status.Available,
            version = "0.0.2",
        ),
    )
}
