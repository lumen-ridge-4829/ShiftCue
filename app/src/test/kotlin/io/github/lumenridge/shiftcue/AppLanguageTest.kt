package io.github.lumenridge.shiftcue

import android.app.LocaleManager
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.lumenridge.shiftcue.data.shiftStore
import android.content.res.Configuration
import android.os.LocaleList
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.lumenridge.shiftcue.platform.AppLanguages
import io.github.lumenridge.shiftcue.platform.ShiftApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h850dp")
class AppLanguageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun openPicker() = with(rule) {
        awaitUiText(R.string.navigation_tools)
        uiText(R.string.navigation_tools).performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(hasUiText(R.string.language_change))
        uiText(R.string.language_change).performClick()
    }

    @Test fun pickerUsesEndonymsAndSyncsWithAndroid() = with(rule) {
        val manager = requireNotNull(activity.getSystemService(LocaleManager::class.java))
        openPicker()
        for (name in listOf("English", "简体中文", "日本語")) onNodeWithText(name).assertExists()
        onNode(hasText("日本語") and hasAnyAncestor(isDialog())).performClick()
        uiText(R.string.language_cancel).performClick()
        assertTrue(manager.applicationLocales.isEmpty)
        uiText(R.string.language_change).performClick()
        onNode(hasText("日本語") and hasAnyAncestor(isDialog())).performClick()
        uiText(R.string.language_confirm).performClick()
        waitUntil(10000) { manager.applicationLocales.toLanguageTags() == "ja" }
        runOnUiThread { manager.applicationLocales = LocaleList.forLanguageTags("zh-CN") }
        activityRule.scenario.recreate()
        awaitUiText(R.string.navigation_tools)
        uiText(R.string.navigation_tools).assertIsSelected()
        assertEquals("zh-CN", AppLanguages.selection(activity))
        onNode(hasScrollToIndexAction()).performScrollToNode(hasUiText(R.string.language_change))
        uiText(R.string.language_change).performClick()
        onNode(hasText("简体中文") and hasAnyAncestor(isDialog())).assertIsSelected()
        onNode(hasText(uiString(R.string.language_system, "English")) and hasClickAction()).performClick()
        uiText(R.string.language_confirm).performClick()
        waitUntil(10000) { manager.applicationLocales.isEmpty }
    }

    @Test @Config(sdk = [31], application = FreshUser::class)
    fun android12RestoresSelectionAndLeavesCalendarAndRuntimeAlone() = with(rule) {
        val app = activity.application as ShiftApplication
        awaitUiText(R.string.navigation_home)
        assertEquals("", AppLanguages.selection(activity))
        val settings = runBlocking { app.port.config() }
        val state = runBlocking { app.port.read() }
        openPicker()
        onNode(hasText("日本語") and hasAnyAncestor(isDialog())).performClick()
        uiText(R.string.language_confirm).performClick()
        waitUntil(15000) {
            shadowOf(Looper.getMainLooper()).idle()
            AppCompatDelegate.getApplicationLocales().toLanguageTags() == "ja"
        }
        waitForIdle()
        assertEquals("ja", AppLanguages.localized(app).getString(R.string.language_code))
        activityRule.scenario.recreate()
        awaitUiText(R.string.navigation_tools)
        uiText(R.string.navigation_tools).assertIsSelected()
        assertEquals("ja", activity.getString(R.string.language_code))
        assertEquals(settings, runBlocking { app.port.config() })
        assertEquals(state, runBlocking { app.port.read() })
        assertEquals("ja", runBlocking { AppLanguages.storedChoice(app) })
    }

    class FreshUser : ReturningUser() {
        override val initialTag = ""
    }

    open class ReturningUser : ShiftApplication() {
        open val initialTag = "ja"
        override fun onCreate() {
            // Simulate a prior process. No delegate or activity exists yet.
            runBlocking { shiftStore.edit { it[stringPreferencesKey("app_language")] = initialTag } }
            super.onCreate()
        }
    }

    @Test @Config(sdk = [31], application = ReturningUser::class)
    fun coldStartOnAndroid12RestoresLanguageForUiAndBackground() = with(rule) {
        waitUntil(10000) {
            shadowOf(Looper.getMainLooper()).idle()
            AppLanguages.ready.value && activity.getString(R.string.language_code) == "ja"
        }
        awaitUiText(R.string.navigation_home)
        assertEquals("ja", AppLanguages.localized(activity.application).getString(R.string.language_code))
    }

    @Test fun unsupportedLanguageFallsBackToEnglishAndUsesTheNextSupportedLocale() {
        fun label(tags: String) = rule.activity.createConfigurationContext(Configuration().apply {
            setLocales(LocaleList.forLanguageTags(tags))
        }).getString(R.string.language_code)
        assertEquals("en", label("fr-FR"))
        assertEquals("ja", label("fr-FR,ja-JP"))
        assertEquals("en", label("en-US,ja-JP"))
        assertEquals("zh-CN", label("zh-Hans"))
        assertEquals("zh-CN", label("zh-CN"))
        assertEquals("en", label("zh-Hant-TW"))
    }
}
