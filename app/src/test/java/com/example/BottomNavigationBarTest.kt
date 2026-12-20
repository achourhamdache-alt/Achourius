package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.example.model.AppThemeMode
import com.example.ui.components.AchouriusBottomNavBar
import com.example.ui.components.BottomNavTab
import com.example.ui.theme.AchouriusTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BottomNavigationBarTest {

  @get:Rule val composeRule = createComposeRule()

  private val tabs =
    listOf(
      BottomNavTab(
        route = ROUTE_DOWNLOADER,
        label = "Télécharger",
        selectedIcon = Icons.Rounded.Download,
        unselectedIcon = Icons.Outlined.Download,
        testTag = "nav_tab_downloader",
      ),
      BottomNavTab(
        route = ROUTE_HISTORY,
        label = "Historique",
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_tab_history",
      ),
      BottomNavTab(
        route = ROUTE_BROWSER,
        label = "Navigateur",
        selectedIcon = Icons.Rounded.Public,
        unselectedIcon = Icons.Outlined.Public,
        testTag = "nav_tab_browser",
      ),
      BottomNavTab(
        route = ROUTE_PROTECTION,
        label = "Protection",
        selectedIcon = Icons.Rounded.Security,
        unselectedIcon = Icons.Outlined.Security,
        testTag = "nav_tab_protection",
      ),
    )

  @Test
  fun bottomNavBar_hasNoVisibleTextLabelsAndPreservesAccessibility() {
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        AchouriusBottomNavBar(
          tabs = tabs,
          currentRoute = ROUTE_DOWNLOADER,
          onSelectRoute = {},
        )
      }
    }

    // Strictly zero text nodes inside the bottom navigation bar
    val textNodes =
      composeRule
        .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes()
    assertTrue("Bottom nav bar must not contain visible text nodes, found ${textNodes.size}", textNodes.isEmpty())

    tabs.forEach { tab ->
      assertTrue(
        "Label '${tab.label}' must not be rendered visibly",
        composeRule.onAllNodes(hasText(tab.label, ignoreCase = true)).fetchSemanticsNodes().isEmpty(),
      )
      composeRule.onNodeWithTag(tab.testTag)
        .assertIsDisplayed()
        .assertContentDescriptionEquals(tab.label)
    }

    composeRule.onNodeWithTag("nav_tab_downloader").assertIsSelected()
    composeRule.onNodeWithTag("nav_tab_history").assertIsNotSelected()
    composeRule.onNodeWithTag("nav_tab_browser").assertIsNotSelected()
    composeRule.onNodeWithTag("nav_tab_protection").assertIsNotSelected()
  }

  @Test
  fun bottomNavBar_distributesSlotsEvenlyWithGenerousTouchTargets() {
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        Box(modifier = Modifier.width(360.dp)) {
          AchouriusBottomNavBar(
            tabs = tabs,
            currentRoute = ROUTE_HISTORY,
            onSelectRoute = {},
          )
        }
      }
    }

    val bounds = tabs.map { composeRule.onNodeWithTag(it.testTag).getUnclippedBoundsInRoot() }
    val firstWidth = bounds.first().width

    bounds.forEachIndexed { index, rect ->
      assertTrue(
        "Tab ${tabs[index].testTag} width (${rect.width}) must be >= 48.dp",
        rect.width >= 48.dp,
      )
      assertTrue(
        "Tab ${tabs[index].testTag} height (${rect.height}) must be >= 48.dp",
        rect.height >= 48.dp,
      )
      assertTrue(
        "Tab ${tabs[index].testTag} width (${rect.width}) should match first tab width ($firstWidth)",
        abs((rect.width - firstWidth).value) <= 1f,
      )
    }
  }

  @Test
  fun bottomNavBar_switchesActiveTabAcrossAllThemes() {
    var activeRoute by mutableStateOf(ROUTE_DOWNLOADER)
    var themeMode by mutableStateOf(AppThemeMode.LIGHT)

    composeRule.setContent {
      AchouriusTheme(themeMode = themeMode) {
        AchouriusBottomNavBar(
          tabs = tabs,
          currentRoute = activeRoute,
          onSelectRoute = { activeRoute = it },
        )
      }
    }

    listOf(AppThemeMode.LIGHT, AppThemeMode.DARK, AppThemeMode.AMOLED).forEach { mode ->
      composeRule.runOnIdle { themeMode = mode }
      composeRule.waitForIdle()

      tabs.forEach { tab ->
        composeRule.onNodeWithTag(tab.testTag).performClick()
        composeRule.waitForIdle()
        assertEquals(tab.route, activeRoute)
        composeRule.onNodeWithTag(tab.testTag).assertIsSelected()
      }
    }
  }
}
