package dev.nazatric.kubedroid.core.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.googlefonts.GoogleFont.Provider
import androidx.compose.ui.unit.sp
import dev.nazatric.kubedroid.core.ui.R

private val workspaceFontProvider = Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private val WorkspaceSans = FontFamily(
    Font(googleFont = GoogleFont("IBM Plex Sans"), fontProvider = workspaceFontProvider),
)

val WorkspaceCodeFont = FontFamily(
    Font(googleFont = GoogleFont("JetBrains Mono"), fontProvider = workspaceFontProvider),
)

/** Downloadable typefaces use Compose's platform fallback whenever the provider is unavailable. */
val WorkspaceTypography = Typography(
    titleLarge = TextStyle(fontFamily = WorkspaceSans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = WorkspaceSans, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = WorkspaceSans, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = WorkspaceSans, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = WorkspaceSans, fontWeight = FontWeight.Medium, fontSize = 14.sp),
)
