package com.tasklock.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tasklock.app.data.AppDatabase
import com.tasklock.app.data.SettingsStore
import com.tasklock.app.data.ThemeChoice
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.restriction.BlockContent
import com.tasklock.app.restriction.RestrictionSession
import com.tasklock.app.system.AppLanguage
import com.tasklock.app.system.AppLocale
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.ui.OccurrenceActions
import com.tasklock.app.ui.TaskLockTheme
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
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h2000dp")
class ScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var container: AppContainer
    private lateinit var app: AppViewModel

    @Before
    fun open() {
        container = AppContainer(
            context, Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build(),
            SettingsStore(PreferenceDataStoreFactory.create { folder.root.resolve("s.preferences_pb") }),
        )
        app = AppViewModel(container)
    }

    @After
    fun close() = container.db.close()

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        // The app localizes in attachBaseContext; here the activity stays the same, so keep its result registry.
        val registry = androidx.activity.compose.LocalActivityResultRegistryOwner.current!!
        val localized = androidx.compose.runtime.remember { AppLocale.wrap(context) }
        val rtl = localized.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        CompositionLocalProvider(
            androidx.activity.compose.LocalActivityResultRegistryOwner provides registry,
            LocalContainer provides container, LocalContext provides localized,
            LocalConfiguration provides localized.resources.configuration,
            LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        ) { TaskLockTheme(ThemeChoice.LIGHT, content) }
    }

    private fun showEveryScreen(language: AppLanguage) {
        AppLocale.set(context, language)
        val text = AppLocale.wrap(context)
        val screens = listOf<Pair<Int, @Composable () -> Unit>>(
            R.string.app_name to { HomeScreen(app) {} },
            R.string.tab_schedule to { ScheduleScreen(app) {} },
            R.string.tab_tasks to { TasksScreen(app) {} },
            R.string.tab_stats to { StatsScreen {} },
            R.string.tab_settings to { SettingsScreen(app) {} },
            R.string.task_new to { EditorScreen(0, app) {} },
            R.string.review_title to { ReviewScreen(app) {} },
            R.string.focus_title to { FocusScreen(app) {} },
            R.string.calendar_title to { CalendarScreen(app) {} },
            R.string.achievements_title to { AchievementsScreen {} },
            R.string.points_history to { PointsScreen {} },
            R.string.permissions_title to { PermissionsScreen(app) {} },
            R.string.apps_title to { AppsScreen(app, {}) {} },
            R.string.account_title to { AccountScreen(app) {} },
            R.string.backup_title to { BackupScreen(app) {} },
            R.string.about_title to { AboutScreen {} },
            R.string.privacy_title to { PrivacyScreen {} },
        )
        var index by mutableStateOf(0)
        compose.setContent { Frame { androidx.compose.runtime.key(index) { screens[index].second() } } }
        screens.forEachIndexed { i, (title, _) ->
            index = i
            val expected = text.getString(title)
            compose.waitUntil(10_000) { compose.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test
    fun everyScreenOpensInArabic() = showEveryScreen(AppLanguage.ARABIC)

    @Test
    fun everyScreenOpensInEnglish() = showEveryScreen(AppLanguage.ENGLISH)

    private fun item(mode: CommitmentMode) = com.tasklock.app.data.TaskOccurrence(
        "1:1", 1, 1, "Push-ups", 10, mode, confirmCompletion = true, restrictApps = true, scheduledStart = 0, scheduledEnd = 1,
        effectiveStart = 0, effectiveEnd = 1, state = OccurrenceState.ACTIVE, breakAllowance = 300_000,
    )

    @Test
    fun strictModeOffersOnlyCompletionAndBreak() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        compose.setContent { Frame { OccurrenceActions(item(CommitmentMode.STRICT), app, true) } }
        compose.onNodeWithText("Complete task").assertIsDisplayed()
        compose.onNodeWithText("Break Period").assertIsEnabled()
        compose.onNodeWithText("Emergency").assertDoesNotExist()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        compose.onNodeWithText("Postpone").assertDoesNotExist()
        // The confirmation dialog holds a text field, and Robolectric never goes idle with a text field inside a
        // dialog (reproduced with a bare AlertDialog too). That dialog is checked on a real phone instead.
    }

    @Test
    fun usedUpBreakIsDisabled() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        compose.setContent { Frame { OccurrenceActions(item(CommitmentMode.STRICT).copy(breakUsed = 300_000), app, true) } }
        compose.onNodeWithText("Break Period").assertIsNotEnabled()
    }

    @Test
    fun moderateSkipWaitsForTheVisibleCountdown() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        compose.setContent { Frame { OccurrenceActions(item(CommitmentMode.MODERATE).copy(state = OccurrenceState.OVERDUE), app, true) } }
        compose.onNodeWithText("Postpone").assertDoesNotExist()
        compose.onNodeWithText("Skip").performClick()
        compose.onNodeWithText("You can skip in 5 seconds").assertIsDisplayed()
        compose.onAllNodesWithText("Skip").onLast().assertIsNotEnabled()
        // Compose's frame clock and Android's clock advance separately here.
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(6))
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithText("Skip").onLast().assertIsEnabled()
    }

    @Test
    fun skipAppearsOnlyWhenTheTimeIsOver() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        var shown by mutableStateOf(item(CommitmentMode.FLEXIBLE))
        compose.setContent { Frame { OccurrenceActions(shown, app, true) } }
        compose.onNodeWithText("Postpone").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        shown = shown.copy(state = OccurrenceState.OVERDUE)
        compose.onNodeWithText("Skip").assertIsDisplayed()
        compose.onNodeWithText("Complete task").assertIsDisplayed()
        compose.onNodeWithText("Postpone").assertDoesNotExist()
        shown = item(CommitmentMode.STRICT).copy(state = OccurrenceState.OVERDUE)
        compose.onNodeWithText("Complete task").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        compose.onNodeWithText("Emergency").assertDoesNotExist()
        shown = item(CommitmentMode.STRICT).copy(state = OccurrenceState.EXPIRED)
        compose.onNodeWithText("Complete task").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        shown = item(CommitmentMode.STRICT).copy(state = OccurrenceState.AWAITING_START)
        compose.onNodeWithText("Start task").assertIsDisplayed()
        compose.onNodeWithText("Complete task").assertDoesNotExist()
    }

    @Test
    fun blockScreenOffersStartOrShowsOvertime() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        var started = false
        var session by mutableStateOf(RestrictionSession("1:1", "Push-ups", CommitmentMode.STRICT, 0, 60_000, awaitingStart = true))
        var now by mutableStateOf(0L)
        compose.setContent { Frame { BlockContent(session, "Game", now, {}, {}, {}) { started = true } } }
        compose.onNodeWithText("Start task").performClick()
        compose.waitForIdle()
        assert(started)
        session = session.copy(awaitingStart = false)
        now = 125_000
        compose.onNodeWithText("Extra time: 01:05").assertIsDisplayed()
        compose.onNodeWithText("Start task").assertDoesNotExist()
    }

    @Test
    fun strictBlockScreenHasNoEmergency() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        compose.setContent {
            Frame { BlockContent(RestrictionSession("1:1", "Push-ups", CommitmentMode.STRICT, 0, 60_000), "Game", 0, {}, {}, {}) {} }
        }
        compose.onNodeWithText("Game is restricted right now").assertIsDisplayed()
        compose.onNodeWithText("Emergency").assertDoesNotExist()
    }

    @Test
    fun otherBlockScreensHaveEmergencyInTwoSteps() {
        AppLocale.set(context, AppLanguage.ENGLISH)
        var released = false
        compose.setContent {
            Frame { BlockContent(RestrictionSession("1:1", "Push-ups", CommitmentMode.MODERATE, 0, 60_000), "Game", 0, {}, {}, { released = true }) {} }
        }
        compose.onNodeWithText("Game is restricted right now").assertIsDisplayed()
        compose.onNodeWithText("Emergency").performClick()
        assert(!released)
        compose.onNodeWithText("Release my phone").performClick()
        compose.waitForIdle()
        assert(released)
    }
}
