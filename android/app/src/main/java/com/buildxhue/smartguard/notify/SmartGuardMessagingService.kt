package com.buildxhue.smartguard.notify

import com.buildxhue.smartguard.SmartGuardApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch

/**
 * Real FCM push from the trusted backend (Cloud Functions). When the app is in the background, Android shows
 * the notification payload itself on the channel chosen by the backend; this handles foreground delivery
 * and token rotation.
 */
class SmartGuardMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val c = (application as SmartGuardApp).container
        c.scope.launch { runCatching { c.cloud.registerFcmToken(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val n = message.notification ?: return
        val data = message.data
        val c = (application as SmartGuardApp).container
        val sev = data["severity"]?.toIntOrNull() ?: 1
        c.notifier.post(
            deviceId = data["deviceId"] ?: "unknown", tagType = data["type"] ?: "push",
            channel = n.channelId ?: Channels.WARNING, title = n.title ?: "BuildX Smart Guard", body = n.body ?: "", severity = sev,
        )
    }
}
