package com.buildxhue.smartguard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildxhue.smartguard.core.alarm.DisplayState
import com.buildxhue.smartguard.data.prefs.ThemeMode
import com.buildxhue.smartguard.ui.components.DemoBanner
import com.buildxhue.smartguard.ui.components.LineChart
import com.buildxhue.smartguard.ui.components.StatusBanner
import com.buildxhue.smartguard.ui.theme.SmartGuardTheme
import androidx.compose.ui.graphics.Color
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatusBannerUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun staleBannerShowsStaleText() {
        rule.setContent { SmartGuardTheme(ThemeMode.DARK) { StatusBanner(DisplayState.STALE, "Data stale", "No fresh data") } }
        rule.onNodeWithText("Data stale").assertIsDisplayed()
        rule.onNodeWithText("No fresh data").assertIsDisplayed()
    }

    @Test fun demoBannerIsVisible() {
        rule.setContent { SmartGuardTheme(ThemeMode.LIGHT) { DemoBanner() } }
        rule.onNodeWithText("DEMO MODE", substring = true).assertIsDisplayed()
    }

    @Test fun chartWithNoDataShowsEmptyLabel() {
        rule.setContent { SmartGuardTheme(ThemeMode.DARK) { LineChart(listOf(null, null), Color.Red) } }
        rule.onNodeWithText("No data").assertIsDisplayed()
    }
}
