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
) {
    val rejection = (parseDecimal(text, locale, range, maxFractionDigits) as? DecimalParseResult.Rejected)?.reason
    OutlinedTextField(
        value = text,
        onValueChange = { newText ->
            onTextChange(newText)
            val result = parseDecimal(newText, locale, range, maxFractionDigits)
            if (result is DecimalParseResult.Valid) onValueCommit(result.value)
        },
        modifier = modifier,
        textStyle = LocalTextStyle.current.withTabularFigures(),
        label = { Text(label) },
        supportingText = rejection?.let { { Text(decimalErrorMessage(it, locale, range, maxFractionDigits)) } },
        isError = rejection != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

@Composable
private fun decimalErrorMessage(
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
