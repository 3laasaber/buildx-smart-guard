package com.buildxhue.smartguard

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.buildxhue.smartguard.data.prefs.AppSettings
import com.buildxhue.smartguard.ui.navigation.AppNav
import com.buildxhue.smartguard.ui.theme.SmartGuardTheme

class MainActivity : AppCompatActivity() {
    /** Device id from a notification deep link (buildxsg://device/<id>). */
    private val deepLinkDevice = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val container = (application as SmartGuardApp).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            SmartGuardTheme(settings.theme) {
                AppNav(deepLinkDevice = deepLinkDevice.value, onDeepLinkHandled = { deepLinkDevice.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "buildxsg" && data.host == "device") data.lastPathSegment?.let { deepLinkDevice.value = it }
    }
}
