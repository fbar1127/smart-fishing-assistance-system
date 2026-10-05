package com.isdayou.app.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.os.SystemClock
import android.view.ViewOutlineProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.isdayou.app.geo.LatLng
import com.isdayou.app.geo.Zone
import com.isdayou.app.geo.ZoneCheck
import com.isdayou.app.geo.ZoneRepository
import com.isdayou.app.geo.ZoneShape
import com.isdayou.app.sync.Advisory
import com.isdayou.app.sync.SyncState
import com.isdayou.app.sync.SyncStatus
import com.isdayou.app.ui.Advisories
import com.isdayou.app.ui.AdvisoryCard
import com.isdayou.app.ui.advisoriesInEffect
import com.isdayou.app.ui.theme.IsdaCard
import com.isdayou.app.ui.theme.Navy
import com.isdayou.app.ui.theme.OceanBlue
import com.isdayou.app.ui.theme.TealText
import com.isdayou.app.ui.theme.TouchTarget
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shown when there is no GPS fix yet. Approximate center of Laguna de Bay. */
private val LAGUNA_DE_BAY = GeoPoint(14.35, 121.25)

/** Ignore a cached last location older than this, so an old position never shows a wrong banner. */
private const val MAX_LAST_LOCATION_AGE_MS = 2 * 60 * 1000L

private val locationPermissions = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

/** Map tab (Step 3, FR-014–016, NFR-010): zones from Room, the user's location, and the offline zone check. */
@Composable
fun MapScreen(repository: ZoneRepository) {
    val context = LocalContext.current
    var seedError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { repository.seedBundled() }.onFailure { seedError = "Could not load zones.geojson: ${it.message}" }
    }
    val zones by repository.zones.collectAsState(initial = emptyList())
    val shapes = remember(zones) { zones.map(::ZoneShape) }

    var hasPermission by remember { mutableStateOf(hasLocationPermission(context)) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = hasLocationPermission(context)
    }
    LaunchedEffect(Unit) { if (!hasPermission) askPermission.launch(locationPermissions) }
    OnResume { hasPermission = hasLocationPermission(context) }   // e.g. changed in the Settings app

    var me by remember { mutableStateOf<LatLng?>(null) }
    if (hasPermission) LocationUpdates { me = it }

    val inside = me?.let { ZoneCheck.zonesAt(shapes, it, LocalDate.now()) } ?: emptyList()
    val advisories = advisoriesInEffect()   // from Room, so they show offline too (Step 9)
    var centerRequests by remember { mutableIntStateOf(0) }

    // The panel above the map grows to fit its cards, but the map always keeps at least 160 dp (and 35 % on tall phones).
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelMax = minOf(maxHeight - 160.dp, maxHeight * 0.65f)
        Column(Modifier.fillMaxSize()) {
            // Scrolls when there is a lot of text, so the map below always keeps most of the screen.
            // Drawn above the map with its own background, so map tiles can never show through it.
            // The zone warning comes first in the panel, so it is always at the top of the screen.
            val panelScroll = rememberScrollState()
            Box(Modifier.zIndex(1f).fillMaxWidth().heightIn(max = panelMax).background(MaterialTheme.colorScheme.background)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(panelScroll).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                seedError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    !hasPermission -> IsdaCard {
                        Text("Location is off for IsdaYou. The map works, but the zone check needs your location.",
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { askPermission.launch(locationPermissions) }) { Text("Allow location") }
                    }
                    me == null -> StatusLine(Icons.Filled.LocationOn, OceanBlue,
                        "Finding your location… Make sure Location (GPS) is turned on.")
                    inside.isEmpty() -> StatusLine(Icons.Filled.CheckCircle, TealText, "You are not inside any restricted zone.")
                    else -> inside.forEach { ZoneBanner(it, Advisories.forZone(advisories, it.id)) }
                }
                GeneralAdvisories(Advisories.general(advisories))
                ZoneAlertsSetup()
                LastUpdated()
            }
            // When the panel has more below, fade its bottom and show an arrow, so it never looks cut off.
            // (Ignores the last bit of padding, so the hint only shows when real content is hidden.)
            // maxValue is Int.MAX_VALUE until the panel has been measured once.
            val hiddenBelow = panelScroll.maxValue != Int.MAX_VALUE &&
                panelScroll.maxValue - panelScroll.value > with(LocalDensity.current) { 16.dp.toPx() }
            if (hiddenBelow) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Scroll for more", Modifier.padding(end = 12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
            // Clear edge between the panel and the map; the map starts below it.
            HorizontalDivider(thickness = 2.dp, color = MaterialTheme.colorScheme.outlineVariant)
            // The map gets the remaining height and may not draw outside its box (osmdroid draws past it while dragging).
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                ZoneMap(shapes, me, centerRequests)
                if (me != null) {
                    FloatingActionButton(
                        onClick = { centerRequests++ },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                        containerColor = Navy,
                        contentColor = Color.White,
                    ) { Icon(Icons.Filled.LocationOn, contentDescription = "Center on my location") }
                }
            }
        }
    }
}

/** One status line above the map, with a coloured icon. */
@Composable
private fun StatusLine(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(text, fontWeight = FontWeight.Medium)
    }
}

/** "Last updated: <time>" of the Step 5a download sync. The zones above come from Room, online or not. */
@Composable
private fun LastUpdated() {
    val context = LocalContext.current
    val sync by remember { SyncStatus.observe(context) }.collectAsState(initial = SyncState(null, null))
    val time = sync.lastSuccessMillis?.let {
        DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.getDefault())
            .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
    }
    Text(
        "Last updated: ${time ?: "not yet (using built-in zones)"}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    sync.lastError?.let {
        Text("Could not refresh: $it. Showing saved data.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shown only when the point-in-polygon check says the fisher is inside [zone]; lists that zone's advisories. */
@Composable
private fun ZoneBanner(zone: Zone, advisories: List<Advisory>) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Warning, contentDescription = "Warning", Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text("Inside: ${zone.name} — ${zone.ruleText}", style = MaterialTheme.typography.titleMedium)
            }
            advisories.forEach { AdvisoryCard(it) }
        }
    }
}

/** Advisories with no zone and no species. Collapsed at first, so they do not cover the map. */
@Composable
private fun GeneralAdvisories(advisories: List<Advisory>) {
    if (advisories.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, Modifier.heightIn(min = TouchTarget)) {
        Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(6.dp))
        Text("General advisories (${advisories.size}) — ${if (open) "hide" else "show"}", fontWeight = FontWeight.SemiBold)
    }
    if (open) advisories.forEach { AdvisoryCard(it) }
}

/** osmdroid map with the zone polygons and a marker at the user's location. */
@Composable
private fun ZoneMap(shapes: List<ZoneShape>, me: LatLng?, centerRequests: Int) {
    val context = LocalContext.current
    val mapView = remember {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName   // required by the OpenStreetMap tile servers
            osmdroidBasePath = File(context.filesDir, "osmdroid")
            osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")  // tiles seen online stay available offline
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(11.0)
            controller.setCenter(LAGUNA_DE_BAY)
            // Clip tiles and polygons to the view's own rectangle, also during drag/zoom animations.
            clipChildren = true
            outlineProvider = ViewOutlineProvider.BOUNDS
            clipToOutline = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    // Center on the user at the first GPS fix, and again whenever the button is pressed.
    LaunchedEffect(me != null, centerRequests) {
        val p = me ?: return@LaunchedEffect
        mapView.controller.setZoom(17.0)
        mapView.controller.animateTo(GeoPoint(p.lat, p.lng))
    }

    AndroidView({ mapView }, Modifier.fillMaxSize().clipToBounds()) { map ->
        map.overlays.clear()
        shapes.forEach { shape ->
            shape.polygons.forEach { rings ->
                map.overlays.add(Polygon(map).apply {
                    points = rings.first().map { GeoPoint(it.lat, it.lng) }
                    holes = rings.drop(1).map { ring -> ring.map { GeoPoint(it.lat, it.lng) } }
                    title = shape.zone.name
                    snippet = shape.zone.ruleText
                    val active = ZoneCheck.isActiveOn(shape.zone, LocalDate.now())
                    fillPaint.color = if (active) 0x55D32F2F else 0x33808080
                    outlinePaint.color = if (active) 0xFFD32F2F.toInt() else 0xFF808080.toInt()
                    outlinePaint.strokeWidth = 4f
                })
            }
        }
        me?.let {
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(it.lat, it.lng)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                title = "You are here"
            })
        }
        map.invalidate()
    }
}

/** Fused Location Provider updates while the Map tab is open. GPS works without internet. */
@SuppressLint("MissingPermission")  // only called after the permission check
@Composable
private fun LocationUpdates(onLocation: (LatLng) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onLocation)
    DisposableEffect(Unit) {
        val client = LocationServices.getFusedLocationProviderClient(context)
        client.lastLocation.addOnSuccessListener { loc ->
            val ageMs = loc?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 }
            if (loc != null && ageMs != null && ageMs < MAX_LAST_LOCATION_AGE_MS) latest(LatLng(loc.latitude, loc.longitude))
        }
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { latest(LatLng(it.latitude, it.longitude)) }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L).build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        onDispose { client.removeLocationUpdates(callback) }
    }
}

private fun hasLocationPermission(context: Context) = locationPermissions.any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}
