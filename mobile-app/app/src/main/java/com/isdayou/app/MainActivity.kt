package com.isdayou.app

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.ZoneAlerts
import com.isdayou.app.geo.ZoneRepository
import com.isdayou.app.map.MapScreen
import com.isdayou.app.ml.FishClassifier
import com.isdayou.app.sync.DownloadSync
import com.isdayou.app.ui.IdentifyScreen
import com.isdayou.app.ui.LibraryScreen
import com.isdayou.app.ui.theme.IsdaYouTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    // Loaded once. If a file is missing, the error is shown on screen instead of crashing.
    private val classifier: Result<FishClassifier> by lazy { runCatching { FishClassifier(this) } }
    private val species: Result<SpeciesRepository> by lazy { runCatching { SpeciesRepository(this) } }
    private val zones: ZoneRepository by lazy { ZoneRepository(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val openMap = intent.getBooleanExtra(ZoneAlerts.EXTRA_OPEN_MAP, false)   // tapped a zone alert
        setContent {
            IsdaYouTheme { App(classifier, species, zones, initialTab = if (openMap) MAP_TAB else 0) }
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

    /** Every model label should have a species.json entry; missing ones show "Details coming soon" (Step 7). */
    private fun warnMissingSpecies() = lifecycleScope.launch(Dispatchers.IO) {
        val model = classifier.getOrNull() ?: return@launch
        val repo = species.getOrNull() ?: return@launch
        repo.missingLabels(model.labels).forEach { Log.w(TAG, "labels.txt \"$it\" has no species.json entry") }
    }

    override fun onDestroy() {
        classifier.getOrNull()?.close()
        super.onDestroy()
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
private fun App(classifier: Result<FishClassifier>, species: Result<SpeciesRepository>, zones: ZoneRepository, initialTab: Int) {
    var selected by rememberSaveable { mutableIntStateOf(initialTab) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = selected == i,
                        onClick = { selected = i },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title) },
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (selected) {
                0 -> IdentifyScreen(classifier, species.getOrNull())
                1 -> LibraryScreen(species)
                MAP_TAB -> MapScreen(zones)
                else -> ComingSoon("Catch and identification log — Step 4")
            }
        }
    }
}

@Composable
private fun ComingSoon(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(text) }
}
