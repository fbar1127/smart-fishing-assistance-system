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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.isdayou.app.sync.DownloadSync
import com.isdayou.app.sync.SyncState
import com.isdayou.app.sync.SyncStatus
import com.isdayou.app.ui.Advisories
import com.isdayou.app.ui.AdvisoryCard
import com.isdayou.app.ui.advisoriesInEffect
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.ui.theme.Navy
import com.isdayou.app.ui.theme.OceanBlue
import com.isdayou.app.ui.theme.OnSafeGreen
import com.isdayou.app.ui.theme.SafeGreen
import com.isdayou.app.ui.theme.SafeGreenContainer
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.SheetInsets
import com.isdayou.app.ui.theme.Space
import com.isdayou.app.ui.theme.TouchTarget
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shown when there is no GPS fix yet. Approximate center of Lapu-Lapu City, Cebu. */
private val LAPU_LAPU_CEBU = GeoPoint(10.3103, 123.9494)

/** Ignore a cached last location older than this, so an old position never shows a wrong banner. */
private const val MAX_LAST_LOCATION_AGE_MS = 2 * 60 * 1000L

private val locationPermissions = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

// Polygon colours by zone type: fish sanctuaries red, other restricted zones orange, not active today gray.
private const val SANCTUARY_LINE = 0xFFD32F2F.toInt()
private const val SANCTUARY_FILL = 0x55D32F2F
private const val OTHER_LINE = 0xFFEF6C00.toInt()
private const val OTHER_FILL = 0x55EF6C00
private const val INACTIVE_LINE = 0xFF808080.toInt()
private const val INACTIVE_FILL = 0x33808080

/** Map tab (Step 3, FR-014–016, NFR-010): zones from Room, the user's location, and the offline zone check. */
@OptIn(ExperimentalMaterial3Api::class)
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
    val general = Advisories.general(advisories)
    var centerRequests by remember { mutableIntStateOf(0) }
    val mapView = rememberMapView()

    // Bottom sheets: the zone(s) to show (by id, so the sheet survives rotation), or the general advisories.
    var sheetZoneIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var showGeneral by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        // The map fills the tab and may not draw outside its box (osmdroid draws past it while dragging).
        Box(Modifier.fillMaxSize().clipToBounds()) {
            ZoneMap(mapView, shapes, me, centerRequests, onZoneTap = { sheetZoneIds = listOf(it.id) })
        }

        // Floating status card at the top; the zone warning is always the first thing on screen.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp).widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            seedError?.let { StatusCard(Icons.Filled.Warning, MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer, MaterialTheme.colorScheme.error, it) }
            when {
                !hasPermission -> StatusCard(Icons.Filled.LocationOn, MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.onSurface, OceanBlue, "Location is off",
                    "The zone check needs your location.") {
                    Button(onClick = { askPermission.launch(locationPermissions) }) { Text("Allow", maxLines = 1) }
                }
                me == null -> StatusCard(Icons.Filled.LocationOn, MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.onSurface, OceanBlue, "Finding your location…",
                    "Turn on Location (GPS)") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { DownloadSync.now(context) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Sync zones now", tint = Navy)
                        }
                        ZoneAlertsSetup()
                    }
                }
                inside.isEmpty() -> StatusCard(Icons.Filled.CheckCircle, SafeGreenContainer, OnSafeGreen, SafeGreen,
                    "Not in a restricted zone", updatedText()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { DownloadSync.now(context) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Sync zones now", tint = OnSafeGreen)
                        }
                        ZoneAlertsSetup()
                    }
                }
                else -> {
                    val first = inside.first()
                    val more = if (inside.size > 1) " (+${inside.size - 1} more)" else ""
                    StatusCard(Icons.Filled.Warning, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError,
                        MaterialTheme.colorScheme.onError, "Inside: ${first.name}$more",
                        first.ruleText.lineSequence().firstOrNull { it.isNotBlank() }?.trim(),
                        onClick = { sheetZoneIds = inside.map { it.id } }) {
                        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Zone details")
                    }
                }
            }
            if (general.isNotEmpty()) {
                // Advisories with no zone and no species, as a small chip so they do not cover the map.
                Surface(onClick = { showGeneral = true }, shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shadowElevation = 3.dp, modifier = Modifier.heightIn(min = TouchTarget)) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Info, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(6.dp))
                        Text("General advisories (${general.size})", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }

        Legend(Modifier.align(Alignment.BottomStart).padding(12.dp))

        // Zoom and my-location buttons, stacked at the bottom right (pinch-to-zoom still works).
        Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            SmallFloatingActionButton(onClick = { mapView.controller.zoomIn() }, Modifier.size(TouchTarget),
                containerColor = MaterialTheme.colorScheme.surface, contentColor = Navy) {
                Icon(Icons.Filled.Add, contentDescription = "Zoom in")
            }
            SmallFloatingActionButton(onClick = { mapView.controller.zoomOut() }, Modifier.size(TouchTarget),
                containerColor = MaterialTheme.colorScheme.surface, contentColor = Navy) {
                Text("−", fontSize = 26.sp, modifier = Modifier.padding(bottom = 2.dp))   // no "Remove" icon in icons-core
            }
            if (me != null) {
                FloatingActionButton(onClick = { centerRequests++ }, containerColor = Navy, contentColor = Color.White) {
                    Icon(Icons.Filled.LocationOn, contentDescription = "Center on my location")
                }
            }
        }
    }

    sheetZoneIds?.let { ids ->
        val shown = ids.mapNotNull { id -> zones.firstOrNull { it.id == id } }
        if (shown.isEmpty()) return@let
        ModalBottomSheet(onDismissRequest = { sheetZoneIds = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { SheetInsets }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                shown.forEach { ZoneDetails(it, Advisories.forZone(advisories, it.id)) }
            }
        }
    }
    if (showGeneral) {
        ModalBottomSheet(onDismissRequest = { showGeneral = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { SheetInsets }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("General advisories", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                general.forEach { AdvisoryCard(it) }
            }
        }
    }
}

/** The compact floating status card: icon, one bold line, one small line, and an optional button on the right. */
@Composable
private fun StatusCard(
    icon: ImageVector,
    container: Color,
    content: Color,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = CardDefaults.cardColors(containerColor = container, contentColor = content)
    val elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    val shape = RoundedCornerShape(20.dp)
    val body: @Composable () -> Unit = {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp).heightIn(min = TouchTarget),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            trailing?.let { Spacer(Modifier.width(4.dp)); it() }
        }
    }
    if (onClick != null) Card(onClick, Modifier.fillMaxWidth(), shape = shape, colors = colors, elevation = elevation) { body() }
    else Card(Modifier.fillMaxWidth(), shape = shape, colors = colors, elevation = elevation) { body() }
}

/** "Updated 3:49 PM" (or the date if not today) of the Step 5a download sync. The zones come from Room, online or not. */
@Composable
private fun updatedText(): String {
    val context = LocalContext.current
    val sync by remember { SyncStatus.observe(context) }.collectAsState(initial = SyncState(null, null))
    val updated = sync.lastSuccessMillis?.let {
        val time = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
        val pattern = if (time.toLocalDate() == LocalDate.now()) "h:mm a" else "MMM d, h:mm a"
        "Updated ${DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(time)}"
    } ?: "Using built-in zones"
    return if (sync.lastError != null) "$updated · sync error: ${sync.lastError}" else updated
}

/** Small "Legend" chip at the bottom left; tap to open or close the colour key. */
@Composable
private fun Legend(modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(onClick = { open = !open }, modifier = modifier.heightIn(min = TouchTarget), shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(if (open) "Hide legend" else "Legend", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            if (open) {
                LegendRow(Color(SANCTUARY_LINE), "Fish sanctuary")
                LegendRow(Color(OTHER_LINE), zoneTypeLabel("other"))
                LegendRow(Color(INACTIVE_LINE), "Not active today")
            }
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).background(color.copy(alpha = 0.6f), CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

/** Everything stored for one zone. Only the zone's own fields are shown; nothing is added or guessed. */
@Composable
private fun ZoneDetails(zone: Zone, advisories: List<Advisory>) {
    val active = ZoneCheck.isActiveOn(zone, LocalDate.now())
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(zone.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(zoneTypeLabel(zone.zoneType), container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer, icon = null)
                // Neutral teal: red is kept for "Inside: <zone>" and advisories only.
                if (active) Badge("Active", container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer, icon = null)
                else Badge("Not active today",
                    container = MaterialTheme.colorScheme.surfaceVariant, content = MaterialTheme.colorScheme.onSurfaceVariant, icon = null)
            }
        }
        if (zone.ruleText.isNotBlank()) Detail("Rule", zone.ruleText)
        if (zone.authority.isNotBlank()) Detail("Authority", zone.authority)
        activeDates(zone)?.let { Detail("Active dates", it) }
        advisories.forEach { AdvisoryCard(it) }
    }
}

@Composable
private fun Detail(title: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SectionLabel(title)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** "fish_sanctuary" → "Fish sanctuary"; "other" is shown as "Protected area" (display text only, the data stays "other"). */
private fun zoneTypeLabel(type: String) =
    if (type.trim() == "other") "Protected area"
    else type.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }.ifBlank { "Restricted zone" }

private fun activeDates(zone: Zone): String? {
    fun d(text: String) = runCatching {
        LocalDate.parse(text).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
    }.getOrDefault(text)
    val from = zone.activeFrom
    val to = zone.activeTo
    return when {
        from != null && to != null -> "${d(from)} – ${d(to)}"
        from != null -> "From ${d(from)}"
        to != null -> "Until ${d(to)}"
        else -> null
    }
}

/** The osmdroid map view, created once per Map tab visit. Its own zoom buttons are hidden; ours are in Compose. */
@Composable
private fun rememberMapView(): MapView {
    val context = LocalContext.current
    return remember {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName   // required by the OpenStreetMap tile servers
            osmdroidBasePath = File(context.filesDir, "osmdroid")
            osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")  // tiles seen online stay available offline
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(12.0)
            controller.setCenter(LAPU_LAPU_CEBU)
            // Clip tiles and polygons to the view's own rectangle, also during drag/zoom animations.
            clipChildren = true
            outlineProvider = ViewOutlineProvider.BOUNDS
            clipToOutline = true
        }
    }
}

/** osmdroid map with the zone polygons and a marker at the user's location. Tapping a polygon opens its details. */
@Composable
private fun ZoneMap(mapView: MapView, shapes: List<ZoneShape>, me: LatLng?, centerRequests: Int, onZoneTap: (Zone) -> Unit) {
    val onTap by rememberUpdatedState(onZoneTap)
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
            val active = ZoneCheck.isActiveOn(shape.zone, LocalDate.now())
            val sanctuary = shape.zone.zoneType == "fish_sanctuary"
            shape.polygons.forEach { rings ->
                map.overlays.add(Polygon(map).apply {
                    points = rings.first().map { GeoPoint(it.lat, it.lng) }
                    holes = rings.drop(1).map { ring -> ring.map { GeoPoint(it.lat, it.lng) } }
                    title = shape.zone.name
                    snippet = shape.zone.ruleText
                    fillPaint.color = when { !active -> INACTIVE_FILL; sanctuary -> SANCTUARY_FILL; else -> OTHER_FILL }
                    outlinePaint.color = when { !active -> INACTIVE_LINE; sanctuary -> SANCTUARY_LINE; else -> OTHER_LINE }
                    outlinePaint.strokeWidth = 4f
                    // Our bottom sheet instead of osmdroid's small info bubble.
                    setOnClickListener { _, _, _ -> onTap(shape.zone); true }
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
