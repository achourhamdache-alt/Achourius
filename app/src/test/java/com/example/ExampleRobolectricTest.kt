package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `app name matches Achourius Downloader`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Achourius Downloader", appName)
  }

  @Test
  fun `navigation tabs and url input work smoothly`() {
    composeTestRule.waitForIdle()

    // Home screen displays URL input and Analyze button
    composeTestRule.onNodeWithTag("url_input").assertIsDisplayed()
    composeTestRule.onNodeWithTag("analyze_button").assertIsDisplayed()

    composeTestRule.onNodeWithTag("url_input").performTextInput("https://youtu.be/dQw4w9WgXcQ")
    composeTestRule.waitForIdle()

    // Navigate to History tab
    composeTestRule.onNodeWithTag("nav_tab_history").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("history_search_input").assertIsDisplayed()
    composeTestRule.onNodeWithTag("create_playlist_chip").assertIsDisplayed()

    // Navigate to Browser tab
    composeTestRule.onNodeWithTag("nav_tab_browser").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("browser_address_input").assertIsDisplayed()
    composeTestRule.onNodeWithTag("browser_sniff_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("browser_capture_button").assertIsDisplayed()

    // Navigate to Protection & Settings tab
    composeTestRule.onNodeWithTag("nav_tab_protection").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("export_backup_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("import_backup_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("protection_list").performScrollToNode(hasTestTag("vault_integrity_card"))
    composeTestRule.onNodeWithTag("vault_integrity_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("protection_list").performScrollToNode(hasTestTag("update_security_card"))
    composeTestRule.onNodeWithTag("update_security_card").assertIsDisplayed()
  }
}
