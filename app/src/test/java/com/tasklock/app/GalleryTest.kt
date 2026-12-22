package com.tasklock.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tasklock.app.data.AppDatabase
import com.tasklock.app.data.SaveResult
import com.tasklock.app.data.SettingsStore
import com.tasklock.app.data.TaskDraft
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.data.ThemeChoice
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.restriction.BlockContent
import com.tasklock.app.restriction.RestrictionSession
import com.tasklock.app.system.AppLanguage
import com.tasklock.app.system.AppLocale
import com.tasklock.app.ui.AppBackground
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.ui.RunningTaskCard
import com.tasklock.app.ui.TaskLockTheme
import com.tasklock.app.ui.screens.HomeScreen
import com.tasklock.app.ui.screens.ScheduleScreen
import com.tasklock.app.ui.screens.SettingsScreen
import com.tasklock.app.ui.screens.StatsScreen
import com.tasklock.app.ui.screens.TasksScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalTime

/** Draws the redesigned screens with sample tasks, in both languages. The pictures are kept in build/gallery. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h880dp-xhdpi")
class GalleryTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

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
        val minute = LocalTime.now().let { it.hour * 60 + it.minute }
        fun draft(title: String, start: Int, length: Int, mode: CommitmentMode) =
            TaskDraft(title = title, startMinute = (start + 1440) % 1440, endMinute = (start + length + 1440) % 1440, mode = mode)
        runBlocking {
            container.settings.update { it.copy(theme = ThemeChoice.DARK) }
            listOf(
                draft("برمجة", minute - 10, 60, CommitmentMode.STRICT),
                draft("مراجعة", minute + 70, 30, CommitmentMode.MODERATE),
                draft("10 ضغط و أي تمارين تاني", minute + 120, 20, CommitmentMode.FLEXIBLE),
            ).forEach { check(container.coordinator.save(it) is SaveResult.Saved) }
            container.coordinator.sync()
        }
    }

    @After
    fun close() = container.db.close()

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        val registry = androidx.activity.compose.LocalActivityResultRegistryOwner.current!!
        val localized = androidx.compose.runtime.remember { AppLocale.wrap(context) }
        val rtl = localized.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        CompositionLocalProvider(
            androidx.activity.compose.LocalActivityResultRegistryOwner provides registry,
            LocalContainer provides container, LocalContext provides localized,
            LocalConfiguration provides localized.resources.configuration,
            LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        ) {
            TaskLockTheme(ThemeChoice.DARK) {
                // As in the app: a Surface sets the text colour, the gradient lies on it.
                androidx.compose.material3.Surface { AppBackground { content() } }
            }
        }
    }

    private fun picture(): Bitmap = compose.runOnIdle {
        val view = compose.activity.window.decorView
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
    }

    private fun overdue(mode: CommitmentMode): TaskOccurrence {
        val now = System.currentTimeMillis()
        return TaskOccurrence(
            "9:1", 9, 1, "برمجة", 7, mode, confirmCompletion = true, restrictApps = true,
            scheduledStart = now - 38 * 60_000, scheduledEnd = now - 8 * 60_000 - 42_000,
            effectiveStart = now - 38 * 60_000, effectiveEnd = now - 8 * 60_000 - 42_000, state = OccurrenceState.OVERDUE,
        )
    }

    private fun gallery(language: AppLanguage) {
        AppLocale.set(context, language)
        val text = AppLocale.wrap(context)
        val now = System.currentTimeMillis()
        val running = RestrictionSession("1:1", "برمجة", CommitmentMode.STRICT, now - 600_000, now + 28 * 60_000 + 14_000)
        val screens = listOf<Triple<String, String, @Composable () -> Unit>>(
            Triple("home", text.getString(R.string.app_name)) { HomeScreen(app) {} },
            Triple("schedule", text.getString(R.string.tab_schedule)) { ScheduleScreen(app) {} },
            Triple("tasks", text.getString(R.string.tab_tasks)) { TasksScreen(app) {} },
            Triple("stats", text.getString(R.string.stat_lifetime)) { StatsScreen {} },
            Triple("settings", text.getString(R.string.tab_settings)) { SettingsScreen(app) {} },
            Triple("overtime", text.getString(R.string.overdue_body)) { RunningTaskCard(overdue(CommitmentMode.MODERATE), app, true) },
            Triple("block-strict", text.getString(R.string.block_open_task)) { BlockContent(running, "WhatsApp", now, {}, {}, {}) {} },
            Triple("block-medium", text.getString(R.string.action_emergency)) {
                BlockContent(running.copy(mode = CommitmentMode.MODERATE), "YouTube", now, {}, {}, {}) {}
            },
        )
        var index by mutableStateOf(0)
        compose.setContent { Frame { androidx.compose.runtime.key(index) { screens[index].third() } } }
        screens.forEachIndexed { i, (name, expected, _) ->
            index = i
            compose.waitUntil(10_000) { compose.onAllNodesWithText(expected, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.mainClock.advanceTimeBy(1_000)
            val bitmap = picture()
            val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
            assertTrue("$name is drawn", pixels.toSet().size > 50)
            val file = File("build/gallery/${language.name.lowercase()}-$name.png").apply { parentFile!!.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun arabicGallery() = gallery(AppLanguage.ARABIC)

    @Test
    fun englishGallery() = gallery(AppLanguage.ENGLISH)
}
