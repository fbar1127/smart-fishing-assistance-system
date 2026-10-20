package com.isdayou.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.isdayou.app.R
import com.isdayou.app.ui.theme.IsdaCard
import com.isdayou.app.ui.theme.TealText

/**
 * Welcome, shown on every cold start (see MainActivity). Fits one screen without scrolling: the logo and the waves
 * shrink first on a short screen or with a large font. Works offline and asks for nothing; the fish model keeps
 * loading in the background meanwhile.
 */
@Composable
fun WelcomeScreen(onGetStarted: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Lake waves and a small bangka along the bottom (same drawing as the web portal login), behind the content.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(110.dp)) {
            Image(painterResource(R.drawable.welcome_waves), contentDescription = null,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(90.dp),
                contentScale = ContentScale.FillBounds)
            Image(painterResource(R.drawable.welcome_bangka), contentDescription = null,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 28.dp))
        }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal))
                .padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The logo takes what is left after the text and button, up to 180 dp, so nothing is ever cut off.
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.isdayou_logo), contentDescription = "IsdaYou",
                    modifier = Modifier.widthIn(max = 180.dp).fillMaxWidth(), contentScale = ContentScale.Fit)
            }
            Text("Welcome to IsdaYou", style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, maxLines = 2)
            Spacer(Modifier.height(4.dp))
            Text("Smart fishing assistant for municipal fishers", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            IsdaCard(Modifier.widthIn(max = 420.dp)) {
                Feature(Icons.Filled.Search, "Identify fish, even offline")
                Feature(Icons.Filled.Place, "Check restricted fishing zones")
                Feature(Icons.Filled.Edit, "Log your catches")
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = onGetStarted, Modifier.fillMaxWidth().widthIn(max = 420.dp).heightIn(min = 56.dp)) {
                Text("Get started", style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
            // Leaves the bangka visible under the button on tall screens; shrinks away first on short ones.
            Spacer(Modifier.weight(0.35f))
        }
    }
}

/** One feature row: an icon in a soft teal circle and a short line. */
@Composable
private fun Feature(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = TealText) {
            Icon(icon, contentDescription = null, Modifier.padding(8.dp).size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
