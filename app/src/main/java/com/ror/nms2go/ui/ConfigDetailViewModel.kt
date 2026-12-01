package com.ror.nms2go.ui

import android.util.Patterns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ror.nms2go.ExcelParser
import com.ror.nms2go.data.SenderEntity
import com.ror.nms2go.data.SenderRepository
import com.ror.nms2go.domain.SaveSenderResult
import com.ror.nms2go.domain.SaveSenderUseCase
import com.ror.nms2go.ui.navigation.DestinationArgs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * UI model for the config detail screen. The screen never sees Room types —
 * mapping from [SenderEntity] happens here, in [ConfigDetailViewModel].
 */
data class ConfigDetailItem(
    val inboundEmail: String = "",
    val outboundEmail: String = "",
    val parser: String = "",
    val skipKeywords: String = ""
)

sealed interface ConfigDetailUiState {
    data object Loading : ConfigDetailUiState
    data class Content(
        val item: ConfigDetailItem,
        val isEditing: Boolean,
        val validationErrors: ConfigValidationErrors = ConfigValidationErrors(),
        val saveState: ConfigSaveState = ConfigSaveState.Idle
    ) : ConfigDetailUiState
    data object NotFound : ConfigDetailUiState
}

enum class ConfigSaveError {
    DUPLICATE_EMAIL,
    SAVE_FAILED
}

sealed interface ConfigSaveState {
    data object Idle : ConfigSaveState
    data object Saving : ConfigSaveState
    data object Saved : ConfigSaveState
    data class Failed(val error: ConfigSaveError) : ConfigSaveState
}

data class ConfigValidationErrors(
    val isInboundEmailInvalid: Boolean = false,
    val isOutboundEmailInvalid: Boolean = false
) {
    val hasErrors: Boolean get() = isInboundEmailInvalid || isOutboundEmailInvalid
}

@HiltViewModel
class ConfigDetailViewModel @Inject constructor(
    private val senderRepository: SenderRepository,
    private val saveSenderUseCase: SaveSenderUseCase,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val originalSenderInboundEmail: String? =
        savedStateHandle.get<String>(DestinationArgs.SENDER_EMAIL)?.takeIf { it.isNotBlank() }

    private val _uiState: MutableStateFlow<ConfigDetailUiState> = MutableStateFlow(
        if (originalSenderInboundEmail == null) {
            ConfigDetailUiState.Content(ConfigDetailItem(), isEditing = false)
        } else {
            ConfigDetailUiState.Loading
        }
    )
    val uiState: StateFlow<ConfigDetailUiState> = _uiState.asStateFlow()

    fun canSave(item: ConfigDetailItem): Boolean {
        if (item.parser.isBlank()) return false
        val state = _uiState.value as? ConfigDetailUiState.Content ?: return false
        return state.saveState != ConfigSaveState.Saving &&
            state.saveState != ConfigSaveState.Saved &&
            (!state.isEditing || item != state.item)
    }

    init {
        if (originalSenderInboundEmail != null) {
            viewModelScope.launch {
                val entity = senderRepository.getByEmail(originalSenderInboundEmail)
                _uiState.value = if (entity == null) {
                    ConfigDetailUiState.NotFound
                } else {
                    ConfigDetailUiState.Content(entity.toUiItem(), isEditing = true)
                }
            }
        }
    }

    fun save(item: ConfigDetailItem): Boolean {
        val errors = ConfigValidationErrors(
            isInboundEmailInvalid = !isValidEmail(item.inboundEmail),
            isOutboundEmailInvalid = !isValidEmail(item.outboundEmail)
        )
        if (errors.hasErrors) {
            val currentState = _uiState.value
            if (currentState is ConfigDetailUiState.Content) {
                _uiState.value = currentState.copy(
                    validationErrors = errors,
                    saveState = ConfigSaveState.Idle
                )
            }
            return false
        }

        val currentState = _uiState.value as? ConfigDetailUiState.Content ?: return false
        _uiState.value = currentState.copy(saveState = ConfigSaveState.Saving)
        viewModelScope.launch {
            val result = try {
                saveSenderUseCase(
                    inboundEmailBeforeChange = originalSenderInboundEmail,
                    inboundEmail = item.inboundEmail,
                    outboundEmail = item.outboundEmail,
                    parser = item.parser,
                    skipKeywords = item.skipKeywords
                )
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            val latestState = _uiState.value as? ConfigDetailUiState.Content ?: return@launch
            _uiState.value = when (result) {
                SaveSenderResult.Saved -> latestState.copy(saveState = ConfigSaveState.Saved)
                SaveSenderResult.DuplicateEmail -> latestState.copy(
                    saveState = ConfigSaveState.Failed(ConfigSaveError.DUPLICATE_EMAIL)
                )
                else -> latestState.copy(
                    saveState = ConfigSaveState.Failed(ConfigSaveError.SAVE_FAILED)
                )
            }
        }
        return true
    }

    fun clearValidationErrors() {
        val currentState = _uiState.value
        if (currentState is ConfigDetailUiState.Content &&
            (currentState.validationErrors.hasErrors || currentState.saveState is ConfigSaveState.Failed)
        ) {
            _uiState.value = currentState.copy(
                validationErrors = ConfigValidationErrors(),
                saveState = ConfigSaveState.Idle
            )
        }
    }

    fun delete(email: String) {
        viewModelScope.launch {
            senderRepository.deleteByEmail(email)
        }
    }

    private fun SenderEntity.toUiItem() = ConfigDetailItem(
        inboundEmail = inboundEmail,
        outboundEmail = outboundEmail,
        parser = parser,
        skipKeywords = skipKeywords
    )

    private fun isValidEmail(value: String): Boolean {
        if (value.isBlank()) return false
        return Patterns.EMAIL_ADDRESS.matcher(value.trim()).matches()
    }
}
