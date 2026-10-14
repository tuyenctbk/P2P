package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.navigation.P2PChatNavGraph
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ChatViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val remoteAccentColor by viewModel.remoteAccentColor.collectAsStateWithLifecycle()
            val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current

            val currentLocale = androidx.compose.runtime.remember(appLanguage) {
                if (appLanguage == "SYSTEM" || appLanguage.isEmpty()) {
                    java.util.Locale.getDefault()
                } else {
                    java.util.Locale.forLanguageTag(appLanguage)
                }
            }

            val localizedContext = androidx.compose.runtime.remember(context, currentLocale) {
                val config = android.content.res.Configuration(context.resources.configuration)
                config.setLocale(currentLocale)
                val localized = context.createConfigurationContext(config)
                object : android.content.ContextWrapper(this@MainActivity), androidx.activity.result.ActivityResultRegistryOwner {
                    override fun getResources(): android.content.res.Resources = localized.resources
                    override fun getAssets(): android.content.res.AssetManager = localized.assets
                    override val activityResultRegistry: androidx.activity.result.ActivityResultRegistry
                        get() = this@MainActivity.activityResultRegistry
                }
            }

            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalContext provides localizedContext,
                androidx.activity.compose.LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                MyApplicationTheme(
                    themeMode = themeMode,
                    accentColorHex = remoteAccentColor
                ) {
                    P2PChatNavGraph(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val data = intent.data
        if (data != null && data.scheme == "p2pconnect" && data.host == "add") {
            val ip = data.getQueryParameter("ip")
            val name = data.getQueryParameter("name") ?: "Scanned Peer"
            if (!ip.isNullOrBlank()) {
                viewModel.addManualPeer(ip, name)
            }
        }
    }
}
