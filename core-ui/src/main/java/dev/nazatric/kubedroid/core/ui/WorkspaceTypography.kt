package dev.nazatric.kubedroid.core.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font as GoogleFontResource
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.googlefonts.GoogleFont.Provider

private val GoogleFontsProvider = Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = dev.nazatric.kubedroid.core.ui.R.array.com_google_android_gms_fonts_certs,
)

private fun googleFamily(name: String) = FontFamily(
    GoogleFontResource(
        googleFont = GoogleFont(name),
        fontProvider = GoogleFontsProvider,
    ),
)

/** Font families request IBM Plex Sans and JetBrains Mono, with native fallback when offline. */
object WorkspaceFontFamilies {
    val Sans: FontFamily = googleFamily("IBM Plex Sans")
    val Code: FontFamily = googleFamily("JetBrains Mono")
}

val WorkspaceTypography = Typography(
    titleLarge = Typography().titleLarge.copy(
        fontFamily = WorkspaceFontFamilies.Sans,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = Typography().titleMedium.copy(fontFamily = WorkspaceFontFamilies.Sans),
    bodyLarge = Typography().bodyLarge.copy(fontFamily = WorkspaceFontFamilies.Sans),
    bodyMedium = Typography().bodyMedium.copy(fontFamily = WorkspaceFontFamilies.Sans),
    labelLarge = Typography().labelLarge.copy(fontFamily = WorkspaceFontFamilies.Sans),
)
