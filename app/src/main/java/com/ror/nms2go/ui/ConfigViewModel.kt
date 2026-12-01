package com.ror.nms2go.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ror.nms2go.ExcelParser
import com.ror.nms2go.data.SenderEntity
import com.ror.nms2go.data.SenderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ConfigScreenItem(
    val companyName: String,
    val inboundEmail: String,
    val outboundEmail: String,
    val parser: String,
    val skipKeywords: String
)

@HiltViewModel
class ConfigViewModel @Inject constructor(
    senderRepository: SenderRepository
) : ViewModel() {

    val senders: StateFlow<List<ConfigScreenItem>> = senderRepository.observeAll()
        .map { senders ->
            senders.map { sender ->
                ConfigScreenItem(
                    companyName = ExcelParser.supplierName(sender.parser).orEmpty(),
                    inboundEmail = sender.inboundEmail,
                    outboundEmail = sender.outboundEmail,
                    parser = sender.parser,
                    skipKeywords = sender.skipKeywords
                )
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList()
        )
}
