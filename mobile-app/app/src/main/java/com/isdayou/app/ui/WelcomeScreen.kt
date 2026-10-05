package com.isdayou.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.isdayou.app.R
import com.isdayou.app.ui.theme.TealText

/**
 * First-launch welcome (shown once, see [FirstLaunch]). Works offline and asks for nothing:
 * permissions are still asked where they were before (Map tab, zone alerts).
 */
@Composable
fun WelcomeScreen(onGetStarted: () -> Unit) {
    // The text scrolls above the waves, so on a small phone the button never covers the bangka.
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Image(painterResource(R.drawable.isdayou_logo), contentDescription = "IsdaYou",
                modifier = Modifier.widthIn(max = 200.dp).fillMaxWidth())
            Text("Identify · Protect · Sustain", style = MaterialTheme.typography.titleMedium, color = TealText,
                textAlign = TextAlign.Center)
            Text(
                "Take a photo of a fish to learn what it is, and get warned about restricted zones " +
                    "and lake advisories on Laguna de Bay. Works even without internet.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onGetStarted, Modifier.fillMaxWidth().heightIn(min = 52.dp).widthIn(max = 360.dp)) {
                Text("Get started", style = MaterialTheme.typography.titleMedium)
            }
        }
        // Lake waves and a small bangka along the bottom (same drawing as the web portal login).
        Box(Modifier.fillMaxWidth().height(130.dp)) {
            Image(painterResource(R.drawable.welcome_waves), contentDescription = null,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(110.dp),
                contentScale = ContentScale.FillBounds)
            Image(painterResource(R.drawable.welcome_bangka), contentDescription = null,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 28.dp, top = 4.dp))
        }
    }
}
