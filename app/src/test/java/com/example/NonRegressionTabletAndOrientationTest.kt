package com.example

import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h1200dp-land")
class NonRegressionTabletAndOrientationTest {

  @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `tablet wide screen renders NavigationRail navigates all tabs and survives configuration changes`() {
    composeRule.waitForIdle()

    // On screens >= 600dp wide, MainActivity uses NavigationRail instead of bottom NavigationBar
    composeRule.onNodeWithTag("nav_tab_downloader").assertIsDisplayed()
    composeRule.onNodeWithTag("nav_tab_history").assertIsDisplayed()
    composeRule.onNodeWithTag("nav_tab_browser").assertIsDisplayed()
    composeRule.onNodeWithTag("nav_tab_protection").assertIsDisplayed()

    composeRule.onNodeWithTag("url_input").assertIsDisplayed()

    // Navigate across all tabs on tablet layout
    composeRule.onNodeWithTag("nav_tab_history").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_search_input").assertIsDisplayed()

    composeRule.onNodeWithTag("nav_tab_browser").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("browser_address_input").assertIsDisplayed()

    composeRule.onNodeWithTag("nav_tab_protection").performClick()
    composeRule.waitForIdle()
    composeRule
      .onNodeWithTag("protection_list")
      .performScrollToNode(hasTestTag("maintenance_center_card"))
    composeRule.onNodeWithTag("maintenance_center_card").assertIsDisplayed()

    // Simulate orientation change event handled by Activity without state loss
    composeRule.activityRule.scenario.onActivity { activity ->
      val newConfig = Configuration(activity.resources.configuration).apply {
        orientation = Configuration.ORIENTATION_PORTRAIT
      }
      activity.onConfigurationChanged(newConfig)
      assertTrue(activity.isFinishing.not())
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("maintenance_center_card").assertIsDisplayed()
  }
}
