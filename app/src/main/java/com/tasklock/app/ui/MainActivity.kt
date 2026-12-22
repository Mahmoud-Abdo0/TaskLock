package com.tasklock.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tasklock.app.R
import com.tasklock.app.TaskLockApp
import com.tasklock.app.system.AppLocale
import com.tasklock.app.system.Formats
import com.tasklock.app.ui.screens.AboutScreen
import com.tasklock.app.ui.screens.AccountScreen
import com.tasklock.app.ui.screens.AchievementsScreen
import com.tasklock.app.ui.screens.AppsScreen
import com.tasklock.app.ui.screens.BackupScreen
import com.tasklock.app.ui.screens.CalendarScreen
import com.tasklock.app.ui.screens.EditorScreen
import com.tasklock.app.ui.screens.FocusScreen
import com.tasklock.app.ui.screens.HomeScreen
import com.tasklock.app.ui.screens.PermissionsScreen
import com.tasklock.app.ui.screens.PointsScreen
import com.tasklock.app.ui.screens.PrivacyScreen
import com.tasklock.app.ui.screens.ReviewScreen
import com.tasklock.app.ui.screens.ScheduleScreen
import com.tasklock.app.ui.screens.SettingsScreen
import com.tasklock.app.ui.screens.StatsScreen
import com.tasklock.app.ui.screens.TasksScreen
import kotlinx.coroutines.flow.MutableStateFlow

object Routes {
    const val HOME = "home"
    const val SCHEDULE = "schedule"
    const val TASKS = "tasks"
    const val STATS = "stats"
    const val SETTINGS = "settings"
    const val EDITOR = "editor"
    const val REVIEW = "review"
    const val FOCUS = "focus"
    const val CALENDAR = "calendar"
    const val ACHIEVEMENTS = "achievements"
    const val POINTS = "points"
    const val PERMISSIONS = "permissions"
    const val APPS = "apps"
    const val ACCOUNT = "account"
    const val BACKUP = "backup"
    const val ABOUT = "about"
    const val PRIVACY = "privacy"
}

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as TaskLockApp).container }
    private val app: AppViewModel by viewModels { viewModelFactory { initializer { AppViewModel(container) } } }

    /** Screen asked for by a notification. */
    private val requestedRoute = MutableStateFlow<String?>(null)

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestedRoute.value = intent.getStringExtra(EXTRA_ROUTE)
        setContent {
            // Nothing is drawn until settings are read, so the wrong theme never flashes.
            val settings = app.settings.collectAsStateWithLifecycle().value ?: return@setContent
            TaskLockTheme(settings.theme) {
                CompositionLocalProvider(LocalContainer provides container) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppBackground {
                            val route by requestedRoute.collectAsStateWithLifecycle()
                            AppRoot(app, route) { requestedRoute.value = null }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedRoute.value = intent.getStringExtra(EXTRA_ROUTE)
    }

    override fun onResume() {
        super.onResume()
        app.onResume()
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}

private data class Tab(val route: String, @param:StringRes val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, R.string.tab_home, Icons.Rounded.Home),
    Tab(Routes.SCHEDULE, R.string.tab_schedule, Icons.AutoMirrored.Rounded.EventNote),
    Tab(Routes.TASKS, R.string.tab_tasks, Icons.Rounded.Checklist),
    Tab(Routes.STATS, R.string.tab_stats, Icons.Rounded.BarChart),
    Tab(Routes.SETTINGS, R.string.tab_settings, Icons.Rounded.Settings),
)

private fun NavHostController.openTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/**
 * While TaskLock is on screen, tasks start and end on time even if the system delivers the alarm late
 * (inexact alarms can be minutes late). It only compares the clock with the next known event.
 */
@Composable
private fun Ticker(app: AppViewModel) {
    val now by rememberNow()
    LaunchedEffect(now) { app.onTick() }
}

@Composable
private fun AppRoot(app: AppViewModel, requestedRoute: String?, onRouteOpened: () -> Unit) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val showTabs = route == null || tabs.any { it.route == route }
    Ticker(app)

    LaunchedEffect(requestedRoute) {
        if (requestedRoute != null) {
            if (tabs.any { it.route == requestedRoute }) {
                nav.popBackStack(Routes.HOME, inclusive = false)
            } else {
                nav.navigate(requestedRoute) { launchSingleTop = true }
            }
            onRouteOpened()
        }
    }
    LaunchedEffect(Unit) {
        app.messages.collect { message ->
            val args = message.args.map {
                when (it) {
                    is EpochTime -> Formats.time(context, it.millis)
                    is ResText -> context.getString(it.id)
                    else -> it
                }
            }
            snackbar.showSnackbar(context.getString(message.text, *args.toTypedArray()))
        }
    }

    Row(Modifier.fillMaxSize()) {
        if (wide && showTabs) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.6f)) {
                tabs.forEach { tab ->
                    NavigationRailItem(
                        selected = route == tab.route, onClick = { nav.openTab(tab.route) },
                        icon = { Icon(tab.icon, null) }, label = { Text(stringResource(tab.label)) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!wide && showTabs) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f)) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = route == tab.route, onClick = { nav.openTab(tab.route) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                ),
                                icon = { Icon(tab.icon, null) },
                                label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding).padding(0.dp)) { Destinations(nav, app) }
        }
    }
}

@Composable
private fun Destinations(nav: NavHostController, app: AppViewModel) {
    val back: () -> Unit = { nav.popBackStack() }
    val open: (String) -> Unit = { route ->
        if (tabs.any { it.route == route }) nav.openTab(route) else nav.navigate(route) { launchSingleTop = true }
    }
    NavHost(nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) { HomeScreen(app, open) }
        composable(Routes.SCHEDULE) { ScheduleScreen(app, open) }
        composable(Routes.TASKS) { TasksScreen(app, open) }
        composable(Routes.STATS) { StatsScreen(open) }
        composable(Routes.SETTINGS) { SettingsScreen(app, open) }
        composable("${Routes.EDITOR}/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
            EditorScreen(it.arguments?.getLong("id") ?: 0L, app, back)
        }
        composable(Routes.REVIEW) { ReviewScreen(app, back) }
        composable(Routes.FOCUS) { FocusScreen(app, back) }
        composable(Routes.CALENDAR) { CalendarScreen(app, back) }
        composable(Routes.ACHIEVEMENTS) { AchievementsScreen(back) }
        composable(Routes.POINTS) { PointsScreen(back) }
        composable(Routes.PERMISSIONS) { PermissionsScreen(app, back) }
        composable(Routes.APPS) { AppsScreen(app, open, back) }
        composable(Routes.ACCOUNT) { AccountScreen(app, back) }
        composable(Routes.BACKUP) { BackupScreen(app, back) }
        composable(Routes.ABOUT) { AboutScreen(back) }
        composable(Routes.PRIVACY) { PrivacyScreen(back) }
    }
}
