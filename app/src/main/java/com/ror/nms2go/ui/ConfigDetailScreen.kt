package com.ror.nms2go.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ror.nms2go.ExcelParser
import com.ror.nms2go.R
import com.ror.nms2go.ui.theme.ThemedPreview

@Composable
fun ConfigDetailScreen(
    uiState: ConfigDetailUiState,
    canSave: (ConfigDetailItem) -> Boolean,
    onSave: (ConfigDetailItem) -> Boolean,
    onClearValidationErrors: () -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit
) {
    when (uiState) {
        ConfigDetailUiState.Loading -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }

        ConfigDetailUiState.NotFound -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.config_not_found))
            }
        }

        is ConfigDetailUiState.Content -> {
            DetailForm(
                item = uiState.item,
                isEditing = uiState.isEditing,
                saveError = (uiState.saveState as? ConfigSaveState.Failed)?.error,
                isSaving = uiState.saveState == ConfigSaveState.Saving,
                canSave = canSave,
                validationErrors = uiState.validationErrors,
                onSave = onSave,
                onClearValidationErrors = onClearValidationErrors,
                onDelete = onDelete,
                onBack = onBack
            )
            val saveError = (uiState.saveState as? ConfigSaveState.Failed)?.error
            if (saveError != null) {
                AlertDialog(
                    onDismissRequest = onClearValidationErrors,
                    title = { Text(stringResource(R.string.config_save_error_title)) },
                    text = {
                        Text(
                            stringResource(
                                if (saveError == ConfigSaveError.DUPLICATE_EMAIL) {
                                    R.string.config_email_duplicate
                                } else {
                                    R.string.config_save_failed
                                }
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = onClearValidationErrors) {
                            Text(stringResource(R.string.config_save_error_dismiss))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun DetailForm(
    item: ConfigDetailItem,
    isEditing: Boolean,
    saveError: ConfigSaveError?,
    isSaving: Boolean,
    canSave: (ConfigDetailItem) -> Boolean,
    validationErrors: ConfigValidationErrors,
    onSave: (ConfigDetailItem) -> Boolean,
    onClearValidationErrors: () -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit
) {
    var inboundEmail by rememberSaveable(item.inboundEmail) { mutableStateOf(item.inboundEmail) }
    var outboundEmail by rememberSaveable(item.outboundEmail) { mutableStateOf(item.outboundEmail) }
    var parser by rememberSaveable(item.parser) { mutableStateOf(item.parser) }
    var skipKeywords by rememberSaveable(item.skipKeywords) { mutableStateOf(item.skipKeywords) }
    val editedItem = item.copy(
        inboundEmail = inboundEmail,
        outboundEmail = outboundEmail,
        parser = parser,
        skipKeywords = skipKeywords
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(20.dp)
    ) {
        OutlinedTextField(
            value = inboundEmail,
            onValueChange = {
                inboundEmail = it
                onClearValidationErrors()
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.config_sender_label)) },
            singleLine = true,
            isError = validationErrors.isInboundEmailInvalid,
            supportingText = if (validationErrors.isInboundEmailInvalid) {
                { Text(stringResource(R.string.config_email_invalid)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = outboundEmail,
            onValueChange = {
                outboundEmail = it
                onClearValidationErrors()
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.config_receiver_label)) },
            singleLine = true,
            isError = validationErrors.isOutboundEmailInvalid,
            supportingText = if (validationErrors.isOutboundEmailInvalid) {
                { Text(stringResource(R.string.config_email_invalid)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )

        Spacer(Modifier.height(8.dp))
        ParserDropdown(parser = parser, onParserChange = { parser = it })

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = skipKeywords,
            onValueChange = { skipKeywords = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.config_skip_keywords_label)) },
            supportingText = { Text(stringResource(R.string.config_skip_keywords_hint)) },
            singleLine = false,
            minLines = 1
        )

        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    onSave(editedItem)
                },
                enabled = !isSaving && canSave(editedItem),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(
                        if (isSaving) R.string.config_saving_button else R.string.config_save_button
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isEditing) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        onDelete(item.inboundEmail)
                        onBack()
                    },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.config_remove_button),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@ThemedPreview
@Composable
private fun ConfigDetailScreenEditPreview() {
    ThemedPreview {
        ConfigDetailScreen(
            uiState = ConfigDetailUiState.Content(
                ConfigDetailItem(
                    inboundEmail = "billing@acme.com",
                    outboundEmail = "user@example.com",
                    parser = "dekada"
                ),
                isEditing = true
            ),
            canSave = { true },
            onSave = { true },
            onClearValidationErrors = {},
            onDelete = {},
            onBack = {}
        )
    }
}

@ThemedPreview
@Composable
private fun ConfigDetailScreenLoadingPreview() {
    ThemedPreview {
        ConfigDetailScreen(
            uiState = ConfigDetailUiState.Loading,
            canSave = { true },
            onSave = { true },
            onClearValidationErrors = {},
            onDelete = {},
            onBack = {}
        )
    }
}

@ThemedPreview
@Composable
private fun ConfigDetailScreenAddPreview() {
    ThemedPreview {
        ConfigDetailScreen(
            uiState = ConfigDetailUiState.Content(ConfigDetailItem(), isEditing = false),
            canSave = { true },
            onSave = { true },
            onClearValidationErrors = {},
            onDelete = {},
            onBack = {}
        )
    }
}

@ThemedPreview
@Composable
private fun ConfigDetailScreenNotFoundPreview() {
    ThemedPreview {
        ConfigDetailScreen(
            uiState = ConfigDetailUiState.NotFound,
            canSave = { true },
            onSave = { true },
            onClearValidationErrors = {},
            onDelete = {},
            onBack = {}
        )
    }
}

@Composable
private fun ParserDropdown(
    parser: String,
    onParserChange: (String) -> Unit
) {
    val options = remember { ExcelParser.parserOptions() }
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == parser }?.second ?: parser,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.config_parser_label)) },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null
                )
            },
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.second) },
                    onClick = {
                        onParserChange(option.first)
                        expanded = false
                    }
                )
            }
        }
    }
}
