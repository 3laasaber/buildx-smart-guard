package com.buildxhue.smartguard.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.data.repo.LiveMode
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.analytics.AnalyticsScreen
import com.buildxhue.smartguard.ui.auth.AuthScreen
import com.buildxhue.smartguard.ui.calibration.CalibrationScreen
import com.buildxhue.smartguard.ui.components.DemoBanner
import com.buildxhue.smartguard.ui.controls.ControlsScreen
import com.buildxhue.smartguard.ui.dashboard.DeviceScreen
import com.buildxhue.smartguard.ui.home.HomeScreen
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.local.NearbyScreen
import com.buildxhue.smartguard.ui.manage.ManageScreen
import com.buildxhue.smartguard.ui.notifications.NotificationsScreen
import com.buildxhue.smartguard.ui.onboarding.OnboardingScreen
import com.buildxhue.smartguard.ui.settings.SettingsScreen
import com.buildxhue.smartguard.ui.splash.SplashScreen
import com.buildxhue.smartguard.ui.wizard.AddDeviceScreen

object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val AUTH = "auth"
    const val HOME = "home"
    const val NOTIFICATIONS = "notifications"
    const val SETTINGS = "settings"
    const val ADD = "add"
    const val NEARBY = "nearby"
    fun device(id: String) = "device/$id"
    fun analytics(id: String) = "analytics/$id"
    fun controls(id: String) = "controls/$id"
    fun calibration(id: String) = "calibration/$id"
    fun manage(id: String) = "manage/$id"
}

@Composable
fun AppNav(deepLinkDevice: String?, onDeepLinkHandled: () -> Unit) {
    val nav = rememberNavController()
    val vm: MainViewModel = viewModel()
    val live by vm.live.collectAsStateWithLifecycle()
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val topLevel = route == Routes.HOME || route == Routes.NOTIFICATIONS || route == Routes.SETTINGS

    LaunchedEffect(deepLinkDevice, route) {
        if (deepLinkDevice != null && route != null && route != Routes.SPLASH && route != Routes.ONBOARDING && route != Routes.AUTH) {
            nav.navigate(Routes.device(deepLinkDevice))
            onDeepLinkHandled()
        }
    }

    Scaffold(
        bottomBar = {
            if (topLevel) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(route == Routes.HOME, { nav.topLevel(Routes.HOME) }, { Icon(SgIcons.Home, null) }, label = { Text(stringResource(R.string.nav_home)) })
                NavigationBarItem(route == Routes.NOTIFICATIONS, { nav.topLevel(Routes.NOTIFICATIONS) }, {
                    val unread = notifications.count { !it.read }
                    BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) { Icon(SgIcons.Bell, null) }
                }, label = { Text(stringResource(R.string.nav_alerts)) })
                NavigationBarItem(route == Routes.SETTINGS, { nav.topLevel(Routes.SETTINGS) }, { Icon(SgIcons.Settings, null) }, label = { Text(stringResource(R.string.nav_settings)) })
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (live.mode == LiveMode.DEMO) DemoBanner()
            Box(Modifier.weight(1f)) {
                NavHost(nav, startDestination = Routes.SPLASH, enterTransition = { fadeIn() }, exitTransition = { fadeOut() }) {
                    composable(Routes.SPLASH) { SplashScreen(vm) { next -> nav.navigate(next) { popUpTo(Routes.SPLASH) { inclusive = true } } } }
                    composable(Routes.ONBOARDING) { OnboardingScreen(vm) { next -> nav.navigate(next) { popUpTo(Routes.ONBOARDING) { inclusive = true } } } }
                    composable(Routes.AUTH) { AuthScreen(vm) { nav.navigate(Routes.HOME) { popUpTo(Routes.AUTH) { inclusive = true } } } }
                    composable(Routes.HOME) { HomeScreen(vm, nav) }
                    composable(Routes.NOTIFICATIONS) { NotificationsScreen(vm, nav) }
                    composable(Routes.SETTINGS) { SettingsScreen(vm) { nav.navigate(Routes.AUTH) { popUpTo(0) } } }
                    composable(Routes.ADD) { AddDeviceScreen(onBack = { nav.popBackStack() }, onDone = { id -> nav.navigate(Routes.device(id)) { popUpTo(Routes.HOME) } }) }
                    composable(Routes.NEARBY) { NearbyScreen(vm, onBack = { nav.popBackStack() }, onOpen = { id -> nav.navigate(Routes.device(id)) }) }
                    composable("device/{id}") { e -> DeviceScreen(vm, nav, e.arguments?.getString("id") ?: "") }
                    composable("analytics/{id}") { e -> AnalyticsScreen(e.arguments?.getString("id") ?: "") { nav.popBackStack() } }
                    composable("controls/{id}") { e -> ControlsScreen(e.arguments?.getString("id") ?: "", nav) }
                    composable("calibration/{id}") { e -> CalibrationScreen(e.arguments?.getString("id") ?: "") { nav.popBackStack() } }
                    composable("manage/{id}") { e -> ManageScreen(vm, e.arguments?.getString("id") ?: "", onBack = { nav.popBackStack() }, onRemoved = { nav.navigate(Routes.HOME) { popUpTo(Routes.HOME) { inclusive = true } } }) }
                }
            }
        }
    }
}

private fun NavHostController.topLevel(route: String) = navigate(route) {
    popUpTo(Routes.HOME) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
