package com.ror.nms2go.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ror.nms2go.data.AppDatabase
import com.ror.nms2go.data.QrSender
import com.ror.nms2go.data.SenderEntity
import com.ror.nms2go.data.SentOrderWithItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SenderViewModel(application: Application) : AndroidViewModel(application) {
    private val senderDao = AppDatabase.getInstance(application).senderDao()
    private val orderDao = AppDatabase.getInstance(application).orderDao()

    val senders: StateFlow<List<SenderEntity>> = senderDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val orders: StateFlow<List<SentOrderWithItems>> = orderDao.observeAllOrders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun order(id: Long): Flow<SentOrderWithItems?> = orderDao.observeOrder(id)

    fun addSender(companyName: String, email: String, receiverEmail: String, parser: String) {
        val company = companyName.trim()
        val normalizedEmail = email.trim()
        val receiver = receiverEmail.trim()
        val parserValue = parser.trim()
        if (company.isBlank() || normalizedEmail.isBlank()) return
        viewModelScope.launch {
            senderDao.insert(
                SenderEntity(
                    companyName = company,
                    email = normalizedEmail,
                    receiverEmail = receiver,
                    parser = parserValue
                )
            )
        }
    }

    fun updateSender(id: Long, companyName: String, email: String, receiverEmail: String, parser: String) {
        val existing = senders.value.firstOrNull { it.id == id } ?: return
        val company = companyName.trim()
        val normalizedEmail = email.trim()
        val receiver = receiverEmail.trim()
        val parserValue = parser.trim()
        if (company.isBlank() || normalizedEmail.isBlank()) return
        viewModelScope.launch {
            senderDao.update(
                existing.copy(
                    companyName = company,
                    email = normalizedEmail,
                    receiverEmail = receiver,
                    parser = parserValue
                )
            )
        }
    }

    fun removeSender(id: Long) {
        viewModelScope.launch {
            senderDao.deleteById(id)
        }
    }

    fun applyScannedSenders(items: List<QrSender>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val existing = senderDao.getAll()
            val handledIds = mutableSetOf<Long>()
            val seenKeys = mutableSetOf<String>()
            for (item in items) {
                val company = item.company.trim()
                val email = item.email.trim()
                val receiver = item.receiver.trim()
                val parser = item.parser.trim()
                if (email.isBlank()) continue
                val key = "${email.lowercase()}|${receiver.lowercase()}"
                if (!seenKeys.add(key)) continue
                val match = existing.firstOrNull { sender ->
                    sender.id !in handledIds && (
                        sender.email.equals(email, ignoreCase = true) ||
                            (receiver.isNotBlank() && sender.receiverEmail.equals(receiver, ignoreCase = true))
                        )
                }
                if (match != null) {
                    handledIds += match.id
                    senderDao.update(
                        match.copy(
                            companyName = company,
                            email = email,
                            receiverEmail = receiver,
                            parser = parser
                        )
                    )
                } else {
                    senderDao.insert(
                        SenderEntity(
                            companyName = company,
                            email = email,
                            receiverEmail = receiver,
                            parser = parser
                        )
                    )
                }
            }
        }
    }
}