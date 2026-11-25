package com.example.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.BlockedUsersScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.VideoCallScreen
import com.example.viewmodel.ChatViewModel

sealed class Screen(val route: String) {
    object Splash : Screen("splash")
    object Onboarding : Screen("onboarding")
    object Home : Screen("home")
    object Chat : Screen("chat")
    object Settings : Screen("settings")
    object VideoCall : Screen("videocall")
    object BlockedUsers : Screen("blocked_users")
}

@Composable
fun P2PChatNavGraph(
    viewModel: ChatViewModel,
    actionLaunchers: com.example.ui.AppActionLaunchers,
    navController: NavHostController = rememberNavController()
) {
    val isOnboardingCompleted by viewModel.isOnboardingCompleted.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingDeepLinkToChat by viewModel.pendingDeepLinkToChat.collectAsStateWithLifecycle()

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val safePopBackStack: () -> Unit = {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        }
    }

    LaunchedEffect(currentRoute) {
        if (currentRoute != null) {
            viewModel.logCustomScreenView(currentRoute)
        }
    }

    // Automatically open Chat when launched or resumed via p2pconnect://add deep link,
    // waiting until Splash completes so Splash never navigates over the deep-linked Chat screen.
    LaunchedEffect(pendingDeepLinkToChat, currentRoute) {
        if (pendingDeepLinkToChat && currentRoute != null && currentRoute != Screen.Splash.route) {
            viewModel.consumePendingDeepLinkChat()
            if (currentRoute != Screen.Chat.route) {
                navController.navigate(Screen.Chat.route) {
                    launchSingleTop = true
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Splash.route,
        enterTransition = { fadeIn(animationSpec = tween(220)) },
        exitTransition = { fadeOut(animationSpec = tween(180)) }
    ) {
        composable(Screen.Splash.route) {
            SplashScreen(
                isOnboardingCompleted = isOnboardingCompleted,
                onSplashComplete = { completed ->
                    val hasDeepLink = viewModel.pendingDeepLinkToChat.value
                    if (hasDeepLink && !completed) {
                        viewModel.completeOnboarding()
                    }
                    val target = if (completed || hasDeepLink) Screen.Home.route else Screen.Onboarding.route
                    navController.navigate(target) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Onboarding.route) {
            OnboardingScreen(
                initialNickname = uiState.myName,
                onFinishOnboarding = { enteredName ->
                    if (!enteredName.isNullOrBlank()) {
                        viewModel.updateNickname(enteredName)
                    }
                    viewModel.completeOnboarding()
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Home.route) {
            HomeScreen(
                viewModel = viewModel,
                actionLaunchers = actionLaunchers,
                onNavigateToChat = { navController.navigate(Screen.Chat.route) },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) }
            )
        }
        composable(
            route = Screen.Chat.route,
            enterTransition = {
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(260)
                ) + fadeIn(tween(200))
            },
            popExitTransition = {
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(240)
                ) + fadeOut(tween(180))
            }
        ) {
            ChatScreen(
                viewModel = viewModel,
                actionLaunchers = actionLaunchers,
                onNavigateBack = safePopBackStack,
                onNavigateToVideoCall = { navController.navigate(Screen.VideoCall.route) }
            )
        }
        composable(
            route = Screen.Settings.route,
            enterTransition = {
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(260)
                ) + fadeIn(tween(200))
            },
            popExitTransition = {
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(240)
                ) + fadeOut(tween(180))
            }
        ) {
            SettingsScreen(
                viewModel = viewModel,
                actionLaunchers = actionLaunchers,
                onNavigateBack = safePopBackStack,
                onNavigateToBlockedUsers = { navController.navigate(Screen.BlockedUsers.route) }
            )
        }
        composable(Screen.BlockedUsers.route) {
            BlockedUsersScreen(
                viewModel = viewModel,
                onNavigateBack = safePopBackStack
            )
        }
        composable(Screen.VideoCall.route) {
            val activeState = viewModel.uiState.collectAsStateWithLifecycle().value
            VideoCallScreen(
                peerName = activeState.selectedPeerName ?: "Peer",
                peerAddress = activeState.selectedPeerAddress ?: "127.0.0.1",
                actionLaunchers = actionLaunchers,
                onEndCall = safePopBackStack
            )
        }
    }
}
