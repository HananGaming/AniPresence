package com.anipresence.playback

import android.content.Context
import android.provider.Settings

/** Framework-only check for notification listener access (no extra dependency). */
object NotificationAccess {
    fun isGranted(context: Context, listenerClass: Class<*>): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false
        return enabled.split(':').any { flattened ->
            val component = android.content.ComponentName.unflattenFromString(flattened)
                ?: return@any false
            component.packageName == context.packageName &&
                component.className == listenerClass.name
        }
    }
}
