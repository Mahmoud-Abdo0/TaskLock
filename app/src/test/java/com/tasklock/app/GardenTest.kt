package com.tasklock.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tasklock.app.data.AppDatabase
import com.tasklock.app.data.SettingsStore
import com.tasklock.app.data.ThemeChoice
import com.tasklock.app.data.UserProfile
import com.tasklock.app.domain.DisciplineLevel
import com.tasklock.app.system.AppLanguage
import com.tasklock.app.system.AppLocale
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.DarkColors
import com.tasklock.app.ui.GARDEN_OPACITY
import com.tasklock.app.ui.GardenPicture
import com.tasklock.app.ui.GardenStage
import com.tasklock.app.ui.LightColors
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.ui.TaskLockTheme
import com.tasklock.app.ui.Tone
import com.tasklock.app.ui.label
import com.tasklock.app.ui.screens.HomeScreen
import com.tasklock.app.ui.stage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Draws for real. The pictures are kept in build/garden to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h860dp-mdpi")
class GardenTest {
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
    }

    @After
    fun close() = container.db.close()

    /** captureToImage waits for a real display, so the window is drawn into a bitmap instead. */
    private fun picture(): Bitmap = compose.runOnIdle {
        val view = compose.activity.window.decorView
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
    }

    private fun save(bitmap: Bitmap, name: String) {
        val file = File("build/garden/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun everyLevelHasItsOwnPicture() {
        assertEquals(GardenStage.entries, DisciplineLevel.entries.map { it.stage })
        var stage by mutableStateOf(GardenStage.SEEDLING)
        var theme by mutableStateOf(ThemeChoice.LIGHT)
        compose.setContent {
            TaskLockTheme(theme) {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) { GardenPicture(stage, 1f, 300.dp) }
            }
        }
        for (choice in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            theme = choice
            val hashes = GardenStage.entries.map {
                stage = it
                compose.waitForIdle()
                val bitmap = picture()
                save(bitmap, "stage-${it.ordinal + 1}-${choice.name.lowercase()}")
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                assertTrue("$it is drawn", pixels.toSet().size > 20)
                pixels.contentHashCode()
            }
            assertEquals("All different", GardenStage.entries.size, hashes.toSet().size)
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = a.luminance() to b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    @Test
    fun textStaysReadableOnThePlantAndEverywhereElse() {
        assertEquals(0.25f, GARDEN_OPACITY, 0f)
        for ((dark, colors) in listOf(false to LightColors, true to DarkColors)) {
            Tone.entries.forEach { tone ->
                val behind = tone.color(dark).copy(alpha = GARDEN_OPACITY).compositeOver(colors.background)
                for (text in listOf(colors.onBackground, colors.onSurfaceVariant)) {
                    assertTrue("$tone dark=$dark ${contrast(text, behind)}", contrast(text, behind) >= 4.5f)
                }
            }
            fun pairs(c: ColorScheme) = listOf(
                c.onPrimary to c.primary, c.onPrimaryContainer to c.primaryContainer, c.onSecondary to c.secondary,
                c.onSecondaryContainer to c.secondaryContainer, c.onTertiary to c.tertiary, c.onTertiaryContainer to c.tertiaryContainer,
                c.onError to c.error, c.onErrorContainer to c.errorContainer, c.onSurface to c.surface, c.onSurface to c.surfaceContainerHighest,
                c.onSurfaceVariant to c.surfaceContainerLow, c.onSurfaceVariant to c.surfaceContainerHighest, c.primary to c.surfaceContainerLow,
                c.primary to c.surfaceContainerHigh, c.error to c.surfaceContainerHigh,
            )
            pairs(colors).forEachIndexed { index, (text, back) ->
                assertTrue("Pair $index dark=$dark ${contrast(text, back)}", contrast(text, back) >= 4.5f)
            }
        }
    }

    private fun showHome(language: AppLanguage, theme: ThemeChoice, points: Long, name: String) {
        AppLocale.set(context, language)
        runBlocking { container.db.scores().saveProfile(UserProfile(balance = points, lifetimeEarned = points)) }
        val opened = mutableListOf<String>()
        var shown by mutableStateOf(0)
        compose.setContent {
            val localized = remember { AppLocale.wrap(context) }
            val rtl = localized.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides compose.activity, LocalContainer provides container,
                LocalContext provides localized, LocalConfiguration provides localized.resources.configuration,
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                // A new key is like opening the screen again after a restart.
                TaskLockTheme(theme) { key(shown) { HomeScreen(app) { opened += it } } }
            }
        }
        val text = AppLocale.wrap(context)
        val plant = text.getString(DisciplineLevel.of(points).stage.label)
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(plant).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { runBlocking { container.settings.currentDevice().seenLevel } == DisciplineLevel.of(points).ordinal }
        compose.waitForIdle()
        save(picture(), name)
        val add = text.getString(R.string.task_new)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(add))
        compose.onNodeWithText(add).performClick()
        compose.waitForIdle()
        assertEquals("The picture does not take any touches", 1, opened.size)
        shown = 1
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(plant).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(plant).assertIsDisplayed()
    }

    @Test
    fun homeOnAPhoneInArabic() = showHome(AppLanguage.ARABIC, ThemeChoice.LIGHT, 600, "home-phone-ar")

    @Test
    fun homeOnAPhoneInEnglishAndDark() = showHome(AppLanguage.ENGLISH, ThemeChoice.DARK, 9_000, "home-phone-en-dark")

    @Test
    @Config(qualifiers = "w320dp-h620dp-mdpi")
    fun homeOnASmallPhone() = showHome(AppLanguage.ARABIC, ThemeChoice.DARK, 2_000, "home-small-ar-dark")

    @Test
    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    fun homeOnATablet() = showHome(AppLanguage.ARABIC, ThemeChoice.DARK, 9_000, "home-tablet-ar-dark")

    @Test
    fun levelDependsOnEarnedPointsOnly() = runBlocking {
        repeat(3) { container.coordinator.sync() }
        assertEquals("Opening the app earns nothing", 0L, container.db.scores().profile()?.lifetimeEarned ?: 0L)
        container.settings.updateDevice { it.copy(seenLevel = 3) }
        assertEquals("Remembered", 3, container.settings.currentDevice().seenLevel)
    }
}
