package com.ror.nms2go.ui

import android.util.Patterns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ror.nms2go.data.SenderEntity
import com.ror.nms2go.data.SenderRepository
import com.ror.nms2go.domain.SaveSenderUseCase
import com.ror.nms2go.ui.navigation.DestinationArgs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * UI model for the config detail screen. The screen never sees Room types —
 * mapping from [SenderEntity] happens here, in [ConfigDetailViewModel].
 */
data class ConfigDetailItem(
    val company: String = "",
    val inboundEmail: String = "",
    val outboundEmail: String = "",
    val parser: String = "",
    val skipKeywords: String = ""
)

sealed interface ConfigDetailUiState {
    data object Loading : ConfigDetailUiState
    data class Content(val item: ConfigDetailItem, val isEditing: Boolean) : ConfigDetailUiState
    data object NotFound : ConfigDetailUiState
}

data class ConfigValidationErrors(
    val inboundEmail: Boolean = false,
    val outboundEmail: Boolean = false
) {
    val hasErrors: Boolean get() = inboundEmail || outboundEmail
}

@HiltViewModel
class ConfigDetailViewModel @Inject constructor(
    private val senderRepository: SenderRepository,
    private val saveSenderUseCase: SaveSenderUseCase,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val originalEmail: String? =
        savedStateHandle.get<String>(DestinationArgs.SENDER_EMAIL)?.takeIf { it.isNotBlank() }

    private val _uiState: MutableStateFlow<ConfigDetailUiState> = MutableStateFlow(
        if (originalEmail == null) {
            ConfigDetailUiState.Content(ConfigDetailItem(), isEditing = false)
        } else {
            ConfigDetailUiState.Loading
        }
    )
    val uiState: StateFlow<ConfigDetailUiState> = _uiState.asStateFlow()

    init {
        if (originalEmail != null) {
            viewModelScope.launch {
                val entity = senderRepository.getByEmail(originalEmail)
                _uiState.value = if (entity == null) {
                    ConfigDetailUiState.NotFound
                } else {
                    ConfigDetailUiState.Content(entity.toUiItem(), isEditing = true)
                }
            }
        }
    }

    fun save(
        companyName: String,
        email: String,
        receiverEmail: String,
        parser: String,
        skipKeywords: String = ""
    ): ConfigValidationErrors {
        val errors = ConfigValidationErrors(
            inboundEmail = !isValidEmail(email),
            outboundEmail = receiverEmail.isNotBlank() && !isValidEmail(receiverEmail)
        )
        if (errors.hasErrors) return errors

        viewModelScope.launch {
            saveSenderUseCase(
                inboundEmailBeforeChange = originalEmail,
                companyName = companyName,
                inboundEmail = email,
                outboundEmail = receiverEmail,
                parser = parser,
                skipKeywords = skipKeywords
            )
        }
        return errors
    }

    fun delete(email: String) {
        viewModelScope.launch {
            senderRepository.deleteByEmail(email)
        }
    }

    private fun SenderEntity.toUiItem() = ConfigDetailItem(
        company = companyName,
        inboundEmail = inboundEmail,
        outboundEmail = outboundEmail,
        parser = parser,
        skipKeywords = skipKeywords
    )

    private fun isValidEmail(value: String): Boolean =
        Patterns.EMAIL_ADDRESS.matcher(value.trim()).matches()
}
