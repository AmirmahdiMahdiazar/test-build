package com.relaysms.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.ui.screens.AdminSettingsScreen
import com.relaysms.app.ui.screens.ConversationScreen
import com.relaysms.app.ui.screens.ForwardingHistoryScreen
import com.relaysms.app.ui.screens.MessagesScreen
import com.relaysms.app.ui.screens.MonitoringSettingsScreen
import com.relaysms.app.ui.screens.NewMessageScreen
import com.relaysms.app.ui.screens.RuleEditorScreen
import com.relaysms.app.ui.screens.RulesScreen
import com.relaysms.app.ui.theme.SurfaceCard

private data class TopTab(val route: String, val label: String, val icon: ImageVector)

private val topTabs = listOf(
    TopTab("messages", "Messages", Icons.Outlined.ChatBubbleOutline),
    TopTab("monitoring", "Monitor", Icons.Outlined.Visibility),
    TopTab("rules", "Rules", Icons.Outlined.Rule),
    TopTab("admin", "Admin", Icons.Outlined.AdminPanelSettings),
    TopTab("history", "History", Icons.Outlined.History)
)

@Composable
fun RelayNavHost(
    app: RelaySmsApp,
    isDefaultSms: Boolean,
    initialRecipient: String?,
    initialBody: String?,
    onConsumeInitialIntent: () -> Unit,
    onRequestDefaultSmsRole: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = topTabs.any { it.route == currentRoute }

    LaunchedEffect(initialRecipient) {
        if (!initialRecipient.isNullOrBlank()) {
            navController.navigate("conversation/${Uri.encode(initialRecipient)}")
            onConsumeInitialIntent()
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = SurfaceCard) {
                    topTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo("messages") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "messages",
            modifier = Modifier.padding(innerPadding),
            enterTransition = {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                    androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240)) { it / 16 }
            },
            exitTransition = {
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180))
            },
            popEnterTransition = {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220))
            },
            popExitTransition = {
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
                    androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(180)) { it / 16 }
            }
        ) {
            composable("messages") {
                MessagesScreen(
                    app = app,
                    isDefaultSms = isDefaultSms,
                    onRequestDefaultSmsRole = onRequestDefaultSmsRole,
                    onOpenConversation = { addr ->
                        navController.navigate("conversation/${Uri.encode(addr)}")
                    },
                    onNewMessage = { navController.navigate("new_message") }
                )
            }
            composable("monitoring") {
                MonitoringSettingsScreen(
                    app = app,
                    onOpenConversation = { addr ->
                        navController.navigate("conversation/${Uri.encode(addr)}")
                    }
                )
            }
            composable("new_message") {
                NewMessageScreen(
                    app = app,
                    initialBody = initialBody.orEmpty(),
                    onBack = { navController.popBackStack() },
                    onSent = { addr ->
                        navController.navigate("conversation/${Uri.encode(addr)}") {
                            popUpTo("messages")
                        }
                    }
                )
            }
            composable(
                route = "conversation/{address}",
                arguments = listOf(navArgument("address") { type = NavType.StringType })
            ) { entry ->
                val address = Uri.decode(entry.arguments?.getString("address").orEmpty())
                ConversationScreen(
                    app = app,
                    address = address,
                    onBack = { navController.popBackStack() }
                )
            }
            composable("rules") {
                RulesScreen(
                    app = app,
                    onCreateRule = { navController.navigate("rule_editor/new") },
                    onEditRule = { id -> navController.navigate("rule_editor/${Uri.encode(id)}") }
                )
            }
            composable(
                route = "rule_editor/{ruleId}",
                arguments = listOf(navArgument("ruleId") { type = NavType.StringType })
            ) { entry ->
                val ruleId = entry.arguments?.getString("ruleId").orEmpty()
                RuleEditorScreen(
                    app = app,
                    ruleId = ruleId.takeIf { it != "new" },
                    onBack = { navController.popBackStack() }
                )
            }
            composable("admin") {
                AdminSettingsScreen(
                    app = app,
                    isDefaultSms = isDefaultSms,
                    onRequestDefaultSmsRole = onRequestDefaultSmsRole,
                    onRequestPermissions = onRequestPermissions
                )
            }
            composable("history") {
                ForwardingHistoryScreen(app = app)
            }
        }
    }
}
