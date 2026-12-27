package dk.rohden.denz.designsystem

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.format.parseDecimal
import java.math.BigDecimal
import java.util.Locale

/**
 * With [emptyText], no value is a valid choice, and the text says what it means. [errorText] is why a value that is
 * fine on its own cannot be used.
 */
@Composable
fun DenzDecimalField(
    text: String,
    onTextChange: (String) -> Unit,
    onValueCommit: (BigDecimal) -> Unit,
    label: String,
    locale: Locale,
    range: ClosedRange<BigDecimal>,
    maxFractionDigits: Int,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    emptyText: String? = null,
    errorText: String? = null,
) {
    val empty = emptyText != null && text.isBlank()
    val result = parseDecimal(text, locale, range, maxFractionDigits)
    val rejection = (result as? DecimalParseResult.Rejected)?.reason.takeUnless { empty }
    OutlinedTextField(
        value = text,
        onValueChange = { newText ->
            onTextChange(newText)
            val parsed = parseDecimal(newText, locale, range, maxFractionDigits)
            if (parsed is DecimalParseResult.Valid) onValueCommit(parsed.value)
        },
        modifier = modifier,
        textStyle = LocalTextStyle.current.withTabularFigures(),
        label = { Text(label) },
        supportingText =
            when {
                errorText != null -> {
                    { Text(errorText) }
                }

                rejection != null -> {
                    { Text(decimalErrorMessage(rejection, locale, range, maxFractionDigits)) }
                }

                empty -> {
                    { Text(checkNotNull(emptyText)) }
                }

                else -> {
                    null
                }
            },
        suffix = suffix?.let { { Text(it) } },
        isError = rejection != null || errorText != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

@Composable
internal fun decimalErrorMessage(
    rejection: DecimalRejection,
    locale: Locale,
    range: ClosedRange<BigDecimal>,
    maxFractionDigits: Int,
): String =
    when (rejection) {
        DecimalRejection.Empty -> {
            stringResource(R.string.decimal_error_empty)
        }

        DecimalRejection.TooLong -> {
            stringResource(R.string.decimal_error_too_long)
        }

        DecimalRejection.Malformed -> {
            stringResource(R.string.decimal_error_malformed)
        }

        DecimalRejection.OutOfRange -> {
            stringResource(
                R.string.decimal_error_out_of_range,
                formatNumber(range.start, locale, maxFractionDigits),
                formatNumber(range.endInclusive, locale, maxFractionDigits),
            )
        }

        DecimalRejection.TooPrecise -> {
            pluralStringResource(R.plurals.decimal_error_too_precise, maxFractionDigits, maxFractionDigits)
        }
    }
