package com.example

import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.attemptAutoSignIn
import com.example.ui.navigation.P2PChatNavGraph
import com.example.ui.rememberAppActionLaunchers
import com.example.ui.theme.MyApplicationTheme
import com.example.util.configureAppCheck
import com.example.viewmodel.ChatViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure Firebase App Check before Compose UI, ViewModels, or Firebase AI calls run.
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
        setContent {
            // Initialize all ActivityResult launchers once at the top-level Activity entry point,
            // outside wrapped locale contexts and nested NavHost/ChatScreen composables.
            val actionLaunchers = rememberAppActionLaunchers(viewModel = viewModel)
            val startupScope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                attemptAutoSignIn(
                    context = this@MainActivity,
                    credentialManager = CredentialManager.create(this@MainActivity),
                    onAuthSuccess = { viewModel.onAuthSessionChanged() },
                    onUnauthenticated = { viewModel.onAuthSessionChanged() },
                    scope = startupScope
                )
            }

            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val remoteAccentColor by viewModel.remoteAccentColor.collectAsStateWithLifecycle()
            val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
            val context = LocalContext.current

            val currentLocale = remember(appLanguage) {
                if (appLanguage == "SYSTEM" || appLanguage.isEmpty()) {
                    java.util.Locale.getDefault()
                } else {
                    java.util.Locale.forLanguageTag(appLanguage)
                }
            }

            val localizedContext = remember(context, currentLocale) {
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

            val layoutDirection = remember(currentLocale) {
                if (TextUtils.getLayoutDirectionFromLocale(currentLocale) == View.LAYOUT_DIRECTION_RTL) {
                    LayoutDirection.Rtl
                } else {
                    LayoutDirection.Ltr
                }
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalLayoutDirection provides layoutDirection,
                LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                MyApplicationTheme(
                    themeMode = themeMode,
                    accentColorHex = remoteAccentColor
                ) {
                    P2PChatNavGraph(
                        viewModel = viewModel,
                        actionLaunchers = actionLaunchers
                    )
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
            val pubKey = data.getQueryParameter("pub")
            if (!ip.isNullOrBlank()) {
                viewModel.handleDeepLinkPeer(ip, name, pubKey)
            }
        }
    }
}
