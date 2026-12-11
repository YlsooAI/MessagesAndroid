package com.yavqo.helloworld.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yavqo.helloworld.MainActivity

/**
 * Android sends this to the app once a new version has replaced the running one.
 * Bringing the activity back means the person lands on the new version without
 * hunting for the icon again.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                },
            )
        }
    }
}
