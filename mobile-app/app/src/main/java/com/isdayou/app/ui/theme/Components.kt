package com.isdayou.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isdayou.app.R

/** Spacing used on every screen, so cards and headings line up the same way everywhere. */
object Space {
    val screen = 16.dp     // outer padding of a screen
    val gap = 12.dp        // between blocks on a screen
    val card = 16.dp       // inside a card
    val inCard = 6.dp      // between lines inside a card
}

/** Minimum height of buttons, so they are easy to hit with wet hands (touch targets ≥ 48 dp). */
val TouchTarget = 48.dp

/** Slim navy bar at the top of the main screens: white IsdaYou symbol and wordmark. 48 dp high. */
@Composable
fun BrandTopBar() {
    Row(
        Modifier.fillMaxWidth().background(Navy).windowInsetsPadding(WindowInsets.statusBars)
            .height(48.dp).padding(horizontal = Space.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.isdayou_symbol_white), contentDescription = null, Modifier.height(22.dp))
        Spacer(Modifier.width(10.dp))
        Text("IsdaYou", color = White, fontFamily = Poppins, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
    }
}

/** A screen heading in Poppins with an optional line under it. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The standard white card with a thin border. Clickable when [onClick] is given. */
@Composable
fun IsdaCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.inCard), content = content)
    }
    if (onClick != null) Card(onClick, modifier.fillMaxWidth(), colors = colors, border = border, content = body)
    else Card(modifier.fillMaxWidth(), colors = colors, border = border, content = body)
}

/** A small pill label, e.g. "Invasive species". Red with a warning icon by default, so advisories stay obvious. */
@Composable
fun Badge(
    text: String,
    container: Color = WarningRed,
    content: Color = White,
    icon: ImageVector? = Icons.Filled.Warning,
) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A small heading inside a card, e.g. "Other possible species". */
@Composable
fun SectionLabel(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color)
}

/** Dark navy header banner for bottom sheets (zone details, species details). */
@Composable
fun SheetHeaderCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Navy,
        contentColor = White,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** A clean separated info card with a dark navy header badge and readable body text below it. */
@Composable
fun DetailBlock(title: String, text: String, small: Boolean = false) {
    if (text.isBlank()) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(color = Navy, contentColor = White, shape = RoundedCornerShape(8.dp)) {
                Text(
                    title,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text,
                style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
                color = if (small) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Window insets for every bottom sheet: the status bar at the top (so a fully expanded sheet's drag handle and title
 * start below the clock and battery) and the navigation bar / keyboard at the bottom.
 */
val SheetInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)
