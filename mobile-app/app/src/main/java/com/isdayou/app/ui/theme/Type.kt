package com.isdayou.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.isdayou.app.R

/** Poppins (bundled in res/font, SIL OFL, licence in assets/licenses) for headings. Body text stays Roboto. */
val Poppins = FontFamily(
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

private val base = Typography()

private fun TextStyle.heading(weight: FontWeight) = copy(fontFamily = Poppins, fontWeight = weight)

val IsdaYouTypography = Typography(
    displaySmall = base.displaySmall.heading(FontWeight.SemiBold),
    headlineLarge = base.headlineLarge.heading(FontWeight.SemiBold),
    headlineMedium = base.headlineMedium.heading(FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.heading(FontWeight.SemiBold),
    titleLarge = base.titleLarge.heading(FontWeight.SemiBold),
    titleMedium = base.titleMedium.heading(FontWeight.SemiBold),
    titleSmall = base.titleSmall.heading(FontWeight.Medium),
    // Slightly larger small text than Material's 12 sp, for reading outdoors.
    bodySmall = base.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)
