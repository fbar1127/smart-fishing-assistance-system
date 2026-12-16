package com.isdayou.app

import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.ZoneAlerts
import com.isdayou.app.geo.ZoneRepository
import com.isdayou.app.log.LogScreen
import com.isdayou.app.map.MapScreen
import com.isdayou.app.ml.FishClassifier
import com.isdayou.app.ml.ModelLoader
import com.isdayou.app.ml.ModelState
import com.isdayou.app.ml.SharedClassifier
import com.isdayou.app.sync.DownloadSync
import com.isdayou.app.sync.ReferenceDatabase
import com.isdayou.app.sync.SpeciesRow
import com.isdayou.app.sync.UploadSync
import com.isdayou.app.ui.IdentifyScreen
import com.isdayou.app.ui.LibraryScreen
import com.isdayou.app.ui.WelcomeScreen
import com.isdayou.app.ui.theme.Aqua
import com.isdayou.app.ui.theme.BrandTopBar
import com.isdayou.app.ui.theme.GrayText
import com.isdayou.app.ui.theme.IsdaYouTheme
import com.isdayou.app.ui.theme.Navy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    // The model loads in the background (SharedClassifier); a missing file is shown on screen instead of crashing.
    private lateinit var classifier: ModelLoader<FishClassifier>
    private val species: Result<SpeciesRepository> by lazy { runCatching { SpeciesRepository(this) } }
    private val zones: ZoneRepository by lazy { ZoneRepository(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash never waits for the network or the model (NFR-002).
        installSplashScreen()
        super.onCreate(savedInstanceState)
        classifier = SharedClassifier.start(applicationContext)   // off the main thread, while the welcome shows
        val openMap = intent.getBooleanExtra(ZoneAlerts.EXTRA_OPEN_MAP, false)   // tapped a zone alert
        setContent {
            IsdaYouTheme {
                // Welcome on every cold start. rememberSaveable survives rotation and coming back from the background,
                // but not a closed app, and it is never saved to disk. A tapped zone alert goes straight to the map.
                var welcome by rememberSaveable { mutableStateOf(!openMap) }
                // Light status bar icons on the navy top bar; dark icons on the light welcome screen.
                LaunchedEffect(welcome) { systemBars(darkIcons = welcome) }
                if (welcome) WelcomeScreen(onGetStarted = { welcome = false })
                else App(classifier, species, zones, initialTab = if (openMap) MAP_TAB else 0)
            }
        }
        // Step 5a: refresh zones, species and advisories from Supabase once online. Offline, the cached data is used.
        DownloadSync.start(applicationContext)
        warnMissingSpecies()
        // Keep the background zone alerts (Step 6a) in step with the cached zones.
        lifecycleScope.launch {
            runCatching { zones.seedBundled() }   // a bad zones.geojson is reported on the Map tab
            zones.zones.collect { runCatching { ZoneAlerts.register(applicationContext) } }
        }
    }

    override fun onStart() {
        super.onStart()
        // Re-sync whenever the user returns to the app so recent admin portal edits arrive immediately.
        DownloadSync.now(applicationContext)
        lifecycleScope.launch { UploadSync.requestIfSharing(applicationContext) }
    }

    /** Draws behind the system bars (the top bar and bottom navigation pad themselves). */
    private fun systemBars(darkIcons: Boolean) {
        enableEdgeToEdge(
            statusBarStyle = if (darkIcons) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            else SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
    }

    /** Every model label should have a species.json entry; missing ones show "Details coming soon" (Step 7). */
    private fun warnMissingSpecies() = lifecycleScope.launch(Dispatchers.IO) {
        val model = (classifier.state.first { it !is ModelState.Loading } as? ModelState.Ready)?.model ?: return@launch
        val repo = species.getOrNull() ?: return@launch
        repo.missingLabels(model.labels).forEach { Log.w(TAG, "labels.txt \"$it\" has no species.json entry") }
    }
}

private data class Tab(val title: String, val icon: ImageVector)

private const val MAP_TAB = 2
private const val TAG = "IsdaYou"

private val tabs = listOf(
    Tab("Identify", Icons.Filled.Search),
    Tab("Library", Icons.Filled.List),
    Tab("Map", Icons.Filled.Place),
    Tab("Log", Icons.Filled.Edit),
)

@Composable
private fun App(classifier: ModelLoader<FishClassifier>, bundled: Result<SpeciesRepository>, zones: ZoneRepository, initialTab: Int) {
    var selected by rememberSaveable { mutableIntStateOf(initialTab) }
    val model by classifier.state.collectAsState()
    // species.json with the admins' portal edits on top (downloaded into Room, works offline). A Flow, so the
    // screens update right after a sync.
    val context = LocalContext.current
    val syncedFlow = remember { ReferenceDatabase.get(context).reference().observeSpecies() }
    val synced by syncedFlow.collectAsState(initial = emptyList())
    val species = remember(bundled, synced) { bundled.map { it.withSynced(synced.map(SpeciesRow::toSpecies)) } }
    Scaffold(
        topBar = { BrandTopBar() },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = selected == i,
                        onClick = { selected = i },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title, fontWeight = if (selected == i) FontWeight.Bold else FontWeight.Medium) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Navy,
                            selectedTextColor = Navy,
                            indicatorColor = Aqua.copy(alpha = 0.45f),   // navy on it: 8.4:1
                            unselectedIconColor = GrayText,
                            unselectedTextColor = GrayText,
                        ),
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (selected) {
                0 -> IdentifyScreen(model, onRetryModel = classifier::load, species = species.getOrNull())
                1 -> LibraryScreen(species)
                MAP_TAB -> MapScreen(zones)
                else -> LogScreen(species.getOrNull())
            }
        }
    }
}
