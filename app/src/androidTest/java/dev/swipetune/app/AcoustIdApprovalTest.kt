package dev.swipetune.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AcoustIdApprovalTest {
    @get:Rule val compose = createComposeRule()

    @Test fun approvalOpensOnlyTheCodeAndSupportsDevicesWithoutABrowser() {
        var destination: String? = null
        compose.setContent {
            ExpressiveSwipeTuneTheme(ThemeMode.DARK, false) {
                Column(Modifier.width(280.dp)) {
                    AcoustIdApproval("TEST-1234") {
                        destination = it
                        throw IllegalArgumentException("No browser installed")
                    }
                }
            }
        }
        val action = compose.onNodeWithText("Approve code TEST-1234")
        action.assertIsDisplayed().performClick()
        assertEquals("https://acoustid.org/link?code=TEST-1234", destination)
        compose.onNodeWithText("acoustid.org/link", substring = true).assertIsDisplayed()
        action.assertIsDisplayed()
    }
}
