package com.ror.nms2go

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.ror.nms2go.ui.ConfigSaveError
import com.ror.nms2go.ui.ConfigSaveState
import com.ror.nms2go.ui.ConfigDetailItem
import com.ror.nms2go.ui.ConfigDetailScreen
import com.ror.nms2go.ui.ConfigDetailUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/**
 * Regression tests: the detail screen used to stay blank when the sender arrived
 * after first composition (async DB load), because field states were initialized
 * from null and never re-initialized. The screen is now driven by
 * [ConfigDetailUiState] emitted from the ViewModel.
 */
class ConfigDetailLateLoadTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun fieldsPopulate_whenContentArrivesAfterLoading() {
        val uiState = MutableStateFlow<ConfigDetailUiState>(ConfigDetailUiState.Loading)
        rule.setContent {
            val state by uiState.collectAsState()
            ConfigDetailScreen(
                uiState = state,
                canSave = { true },
                onSave = { true },
                onClearValidationErrors = {},
                onDelete = {},
                onBack = {}
            )
        }

        // Simulate the async DB load completing after first composition.
        uiState.value = ConfigDetailUiState.Content(
            ConfigDetailItem(
                inboundEmail = "billing@acme.com",
                outboundEmail = "orders@acme.com",
                parser = "dekada",
                skipKeywords = "відмови"
            ),
            isEditing = true
        )
        rule.waitForIdle()

        rule.onNodeWithText("Декада").assertIsDisplayed()
        rule.onNodeWithText("billing@acme.com").assertIsDisplayed()
        rule.onNodeWithText("orders@acme.com").assertIsDisplayed()
        rule.onNodeWithText("відмови").assertIsDisplayed()
    }

    @Test
    fun formHidden_whileLoading() {
        rule.setContent {
            ConfigDetailScreen(
                uiState = ConfigDetailUiState.Loading,
                canSave = { true },
                onSave = { true },
                onClearValidationErrors = {},
                onDelete = {},
                onBack = {}
            )
        }

        // No empty form fields are shown while loading.
        rule.onNodeWithText("Acme Corp").assertDoesNotExist()
    }

    @Test
    fun duplicateEmailErrorKeepsFormOpenAndEditable() {
        var backCalled = false
        rule.setContent {
            ConfigDetailScreen(
                uiState = ConfigDetailUiState.Content(
                    item = ConfigDetailItem(
                        inboundEmail = "duplicate@example.com",
                        outboundEmail = "orders@example.com",
                        parser = "dekada"
                    ),
                    isEditing = false,
                    saveState = ConfigSaveState.Failed(ConfigSaveError.DUPLICATE_EMAIL)
                ),
                canSave = { true },
                onSave = { true },
                onClearValidationErrors = {},
                onDelete = {},
                onBack = { backCalled = true }
            )
        }

        rule.onNodeWithText("Could not save configuration").assertIsDisplayed()
        rule.onAllNodesWithText(
            "This sender email is already configured. Change it or edit the existing configuration."
        ).assertCountEquals(1)
        rule.onNodeWithText("Back to editing").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("duplicate@example.com").assertIsDisplayed()
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        rule.waitForIdle()

        assertFalse(backCalled)
        rule.onNodeWithText("duplicate@example.com").assertIsDisplayed()
    }
}
