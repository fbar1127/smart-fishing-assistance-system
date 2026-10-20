package com.isdayou.app.ui.theme

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// IsdaYou palette (same as the web admin portal). Contrast ratios are for normal text (WCAG AA needs 4.5:1).
val Navy = Color(0xFF143D6B)          // primary; 9.9:1 on LightBlue
val OceanBlue = Color(0xFF1E6BA8)     // secondary; 5.6:1 with white
val Teal = Color(0xFF0F9D8E)          // decoration and large shapes only (white text on it is just 3.4:1)
val TealText = Color(0xFF0B7A6E)      // teal for text and buttons; 5.2:1 on white
val Aqua = Color(0xFF4CCBC6)          // decoration only (indicators, waves)
val LightBlue = Color(0xFFEAF4FB)     // app background
val DarkNavy = Color(0xFF0B2E4A)      // main text; 12.5:1 on LightBlue
val GrayText = Color(0xFF4B5563)      // secondary text; 6.8:1 on LightBlue (brand gray #6B7280 is only 4.3:1 there)
val White = Color(0xFFFFFFFF)

// Warnings stay clearly red (restricted zones, invasive species, advisories).
val WarningRed = Color(0xFFB3261E)    // 6.5:1 with white
val WarningRedContainer = Color(0xFFFCE4E2)
val OnWarningRedContainer = Color(0xFF7A1410)   // 9.0:1 on its container

// "Not in a restricted zone" on the map: green, clearly different from the red zone warning.
val SafeGreenContainer = Color(0xFFDDF3E4)
val OnSafeGreen = Color(0xFF0E4D2A)   // 10:1 on its container
val SafeGreen = Color(0xFF1E7B45)     // icon

// "Not sure" identification result: amber, so it never looks like a confident answer.
val NotSureContainer = Color(0xFFFFF4D6)
val NotSureBorder = Color(0xFFB26A00)
val OnNotSure = Color(0xFF5C3A00)     // 9.3:1 on its container

// Threatened species (conservation status set by admins): orange, between the red warnings and the amber "Not sure".
val ThreatOrange = Color(0xFFC2410C)  // badges; 5.2:1 with white
val ThreatContainer = Color(0xFFFFEDD5)
val OnThreat = Color(0xFF7C2D12)      // 9.0:1 on its container

/** Full Material 3 light scheme from the palette. Dynamic colour (Material You) is not used, so this always shows. */
val IsdaYouColors = lightColorScheme(
    primary = Navy,
    onPrimary = White,
    primaryContainer = Color(0xFFD6E4F5),
    onPrimaryContainer = DarkNavy,
    inversePrimary = Color(0xFFA9C7F0),
    secondary = OceanBlue,
    onSecondary = White,
    secondaryContainer = Color(0xFFD3E7F6),
    onSecondaryContainer = DarkNavy,
    tertiary = TealText,
    onTertiary = White,
    tertiaryContainer = Color(0xFFCDEFEA),
    onTertiaryContainer = Color(0xFF00423B),
    background = LightBlue,
    onBackground = DarkNavy,
    surface = White,
    onSurface = DarkNavy,
    surfaceVariant = Color(0xFFDCE8F2),
    onSurfaceVariant = GrayText,
    surfaceTint = Navy,
    inverseSurface = DarkNavy,
    inverseOnSurface = LightBlue,
    error = WarningRed,
    onError = White,
    errorContainer = WarningRedContainer,
    onErrorContainer = OnWarningRedContainer,
    outline = Color(0xFF5F7287),          // text field borders; 5.0:1 on white
    outlineVariant = Color(0xFFC9D9E8),
    scrim = Color(0xFF000000),
    surfaceBright = White,
    surfaceDim = Color(0xFFD9E6F0),
    surfaceContainerLowest = White,
    surfaceContainerLow = Color(0xFFF7FBFE),
    surfaceContainer = Color(0xFFF1F7FC),
    surfaceContainerHigh = White,         // dialogs and menus are plain white
    surfaceContainerHighest = Color(0xFFE3EEF7),
)
