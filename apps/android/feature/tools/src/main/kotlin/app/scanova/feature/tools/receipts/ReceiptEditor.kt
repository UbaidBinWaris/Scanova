package app.scanova.feature.tools.receipts

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.component.DayPickerDialog
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.PagePicture
import app.scanova.feature.tools.common.PictureAndFields
import java.time.LocalDate

/** One receipt: its picture, and what was read on it to correct. Every change counts at once. */
@Composable
internal fun ReceiptEditor(receipt: ReceiptEntry, onChange: (ReceiptEntry) -> Unit, loadPage: suspend (ReceiptEntry) -> Bitmap?) {
    PictureAndFields(
        picture = { modifier ->
            PagePicture(
                key = receipt.id,
                description = stringResource(R.string.feature_tools_receipts_picture, receipt.documentTitle),
                load = { loadPage(receipt) },
                modifier = modifier,
            )
        },
        fields = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                ScanovaTextField(
                    value = receipt.shop,
                    onValueChange = { onChange(receipt.copy(shop = it.take(MAX_SHOP_LENGTH))) },
                    label = stringResource(R.string.feature_tools_receipts_shop),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                BoxWithConstraints {
                    if (maxWidth >= OneRowWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
                            DateField(receipt.id, receipt.date, { onChange(receipt.copy(date = it)) }, Modifier.weight(1.2f))
                            TotalField(receipt, onChange, Modifier.weight(1f))
                            CurrencyField(receipt, onChange, Modifier.width(CurrencyWidth))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            DateField(receipt.id, receipt.date, { onChange(receipt.copy(date = it)) }, Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
                                TotalField(receipt, onChange, Modifier.weight(1.4f))
                                CurrencyField(receipt, onChange, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun TotalField(receipt: ReceiptEntry, onChange: (ReceiptEntry) -> Unit, modifier: Modifier) {
    ScanovaTextField(
        value = receipt.amount,
        onValueChange = { onChange(receipt.copy(amount = it.take(MAX_AMOUNT_LENGTH))) },
        label = stringResource(R.string.feature_tools_receipts_total),
        errorText = stringResource(R.string.feature_tools_receipts_not_an_amount).takeIf { receipt.amount.isNotBlank() && receipt.total == null },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        modifier = modifier,
    )
}

@Composable
private fun CurrencyField(receipt: ReceiptEntry, onChange: (ReceiptEntry) -> Unit, modifier: Modifier) {
    ScanovaTextField(
        value = receipt.currency,
        onValueChange = { typed -> onChange(receipt.copy(currency = typed.filter(Char::isLetter).uppercase().take(CURRENCY_LENGTH))) },
        label = stringResource(R.string.feature_tools_receipts_currency),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        modifier = modifier,
    )
}

/** Looks like the other fields and opens a calendar. */
@Composable
private fun DateField(key: String, date: LocalDate?, onPick: (LocalDate) -> Unit, modifier: Modifier) {
    var choosing by rememberSaveable(key) { mutableStateOf(false) }
    val label = stringResource(R.string.feature_tools_receipts_date)
    val shown = date?.let(::formatDay) ?: stringResource(R.string.feature_tools_receipts_date_choose)
    val description = stringResource(R.string.feature_tools_receipts_date_description, label, shown)
    Box(
        modifier = modifier
            // The shape of the field inside.
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(role = Role.Button) { choosing = true }
            .semantics { contentDescription = description },
    ) {
        OutlinedTextField(
            value = shown,
            onValueChange = {},
            enabled = false,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
            // Not a field to type in, but no less alive than the others.
            colors = OutlinedTextFieldDefaults.colors(
                disabledTextColor = if (date == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                disabledBorderColor = MaterialTheme.colorScheme.outline,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {},
        )
    }
    if (choosing) {
        DayPickerDialog(
            selected = date,
            onPick = {
                choosing = false
                onPick(it)
            },
            onDismiss = { choosing = false },
        )
    }
}

private const val MAX_SHOP_LENGTH = 120
private const val MAX_AMOUNT_LENGTH = 16
private const val CURRENCY_LENGTH = 3

/** Date, total and currency next to each other need this much at normal text size. */
private val OneRowWidth = 440.dp
private val CurrencyWidth = 92.dp
