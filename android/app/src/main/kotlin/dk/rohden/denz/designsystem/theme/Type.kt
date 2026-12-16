package dk.rohden.denz.designsystem.theme

import androidx.annotation.FontRes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.GoogleFont
import dk.rohden.denz.R
import androidx.compose.ui.text.font.Font as BundledFont
import androidx.compose.ui.text.googlefonts.Font as DownloadableFont

internal const val FONT_PROVIDER_AUTHORITY = "com.google.android.gms.fonts"
internal const val FONT_PROVIDER_PACKAGE = "com.google.android.gms"
internal val fontProviderCertificates = R.array.denz_font_certs

private val GoogleFontProvider =
    GoogleFont.Provider(
        providerAuthority = FONT_PROVIDER_AUTHORITY,
        providerPackage = FONT_PROVIDER_PACKAGE,
        certificates = fontProviderCertificates,
    )

// Each weight lists the downloadable font first and the bundled copy second, so text renders in the bundled
// font at once and swaps only if the provider delivers.
private fun brandFontFamily(
    googleFontName: String,
    @FontRes bundledFont: Int,
    vararg weights: FontWeight,
): FontFamily =
    FontFamily(
        weights.flatMap { weight ->
            listOf(
                DownloadableFont(GoogleFont(googleFontName), GoogleFontProvider, weight),
                BundledFont(
                    bundledFont,
                    weight,
                    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
                ),
            )
        },
    )

private val FrauncesFamily = brandFontFamily("Fraunces", R.font.fraunces, FontWeight.Normal)
private val InterFamily = brandFontFamily("Inter", R.font.inter, FontWeight.Normal, FontWeight.Medium)

internal val DenzTypography =
    with(Typography()) {
        copy(
            displayLarge = displayLarge.copy(fontFamily = FrauncesFamily),
            displayMedium = displayMedium.copy(fontFamily = FrauncesFamily),
            displaySmall = displaySmall.copy(fontFamily = FrauncesFamily),
            headlineLarge = headlineLarge.copy(fontFamily = FrauncesFamily),
            headlineMedium = headlineMedium.copy(fontFamily = FrauncesFamily),
            headlineSmall = headlineSmall.copy(fontFamily = FrauncesFamily),
            titleLarge = titleLarge.copy(fontFamily = InterFamily),
            titleMedium = titleMedium.copy(fontFamily = InterFamily),
            titleSmall = titleSmall.copy(fontFamily = InterFamily),
            bodyLarge = bodyLarge.copy(fontFamily = InterFamily),
            bodyMedium = bodyMedium.copy(fontFamily = InterFamily),
            bodySmall = bodySmall.copy(fontFamily = InterFamily),
            labelLarge = labelLarge.copy(fontFamily = InterFamily),
            labelMedium = labelMedium.copy(fontFamily = InterFamily),
            labelSmall = labelSmall.copy(fontFamily = InterFamily),
        )
    }

internal fun TextStyle.withTabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")
