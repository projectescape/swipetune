package dev.swipetune.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class AlbumSortMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test fun canChangeDirectionAndReturnToTrackOrder() {
        compose.setContent {
            var sort by remember { mutableStateOf(AlbumSort.TRACK) }
            ExpressiveSwipeTuneTheme(ThemeMode.LIGHT, false) {
                AlbumSortMenu(sort) { sort = it }
            }
        }
        compose.onNodeWithText("Track number").performClick()
        compose.onNodeWithText("Track number · descending").performClick()
        compose.onNodeWithContentDescription("Descending").assertIsDisplayed()
        compose.onNodeWithText("Track number").performClick()
        compose.onNodeWithText("Title").performClick()
        compose.onNodeWithText("Title").performClick()
        compose.onNodeWithText("Track number · ascending").performClick()
        compose.onNodeWithContentDescription("Ascending").assertIsDisplayed()
    }
}
