package com.isdayou.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.isdayou.app.BuildConfig
import com.isdayou.app.R
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.log.LogRepository
import com.isdayou.app.log.LogThisCatchButton
import com.isdayou.app.ml.BlurCheck
import com.isdayou.app.ml.FishClassifier
import com.isdayou.app.ml.ModelState
import com.isdayou.app.ml.Prediction
import com.isdayou.app.sync.Advisory
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.ui.theme.IsdaCard
import com.isdayou.app.ui.theme.NotSureBorder
import com.isdayou.app.ui.theme.NotSureContainer
import com.isdayou.app.ui.theme.OnNotSure
import com.isdayou.app.ui.theme.ScreenTitle
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.Space
import com.isdayou.app.ui.theme.TealText
import com.isdayou.app.ui.theme.TouchTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun IdentifyScreen(model: ModelState<FishClassifier>, onRetryModel: () -> Unit, species: SpeciesRepository?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<Prediction?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var blurScore by remember { mutableStateOf<Double?>(null) }   // set when the photo looks blurry (Step 6b)
    var sharpness by remember { mutableStateOf<Double?>(null) }   // shown on every result to calibrate MIN_SHARPNESS
    var fromCamera by remember { mutableStateOf(true) }
    var loggedId by remember { mutableStateOf<String?>(null) }   // the saved identification (Step 4)
    val advisories = advisoriesInEffect()   // from Room, so they show offline too (Step 9)

    fun identify(model: FishClassifier, bmp: Bitmap) {
        busy = true
        scope.launch {
            try {
                val p = withContext(Dispatchers.Default) { model.classify(bmp) }
                // Step 4: every finished result is saved in the on-phone log (also "Not sure"). Nothing is uploaded.
                loggedId = LogRepository.get(context).saveIdentification(p, species)
                result = p
            } catch (e: Exception) {
                error = "Could not identify the photo: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun analyze(uri: Uri) {
        val classifier = (model as? ModelState.Ready)?.model ?: return   // the buttons are disabled until it is ready
        busy = true; error = null; result = null; blurScore = null; sharpness = null
        scope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) { decode(context, uri) }
                photo = bmp
                // Blur check on a separate grayscale copy; the model still gets the original photo.
                val score = withContext(Dispatchers.Default) { BlurCheck.sharpness(bmp) }
                sharpness = score
                if (score < BlurCheck.MIN_SHARPNESS) {
                    blurScore = score
                    busy = false
                } else {
                    identify(classifier, bmp)
                }
            } catch (e: Exception) {
                error = "Could not read the photo: ${e.message}"
                busy = false
            }
        }
    }

    val cameraUri = remember { photoUri(context) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) analyze(cameraUri)
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) analyze(uri)
    }
    fun openCamera() { fromCamera = true; takePicture.launch(cameraUri) }
    fun openGallery() {
        fromCamera = false
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    blurScore?.let { score ->
        AlertDialog(
            onDismissRequest = { blurScore = null },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = NotSureBorder) },
            title = { Text("Photo looks blurry") },
            text = {
                Text("Blurry photos are identified less accurately. Hold the phone steady, use good light, " +
                    "and tap the fish on the screen to focus.\n\nSharpness: %.0f (needs at least %.0f)"
                        .format(score, BlurCheck.MIN_SHARPNESS))
            },
            confirmButton = {
                Button(onClick = { blurScore = null; if (fromCamera) openCamera() else openGallery() }) {
                    Text(if (fromCamera) "Retake photo" else "Choose another")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    blurScore = null
                    val classifier = (model as? ModelState.Ready)?.model
                    val bmp = photo
                    if (classifier != null && bmp != null) identify(classifier, bmp)
                }) { Text("Continue anyway") }
            },
        )
    }

    // The screen itself never scrolls (one screen, buttons always visible at the bottom). Only a long result,
    // e.g. with advisories and alternatives, scrolls inside its own area; a new result starts at its top.
    val resultScroll = rememberScrollState()
    LaunchedEffect(result) { if (result != null) resultScroll.scrollTo(0) }

    Column(
        Modifier.fillMaxSize().padding(Space.screen),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        ScreenTitle("Identify a fish")
        // The model loads in the background when the app opens; the photo buttons wait until it is ready.
        val ready = model is ModelState.Ready
        when (model) {
            ModelState.Loading -> IsdaCard {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Preparing fish identifier…", style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            is ModelState.Failed -> {
                ErrorCard("Fish identifier not loaded: ${model.message}\n" +
                    "Copy species_classifier.tflite and labels.txt into app/src/main/assets.")
                Button(onClick = onRetryModel, modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget)) { Text("Try again") }
            }
            is ModelState.Ready -> Unit
        }
        // Everything between the title and the buttons shares the height that is left.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                result != null -> Column(Modifier.fillMaxSize().verticalScroll(resultScroll),
                    verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    error?.let { ErrorCard(it) }
                    val p = result!!
                    ResultCard(p, photo, species, advisories, sharpness) { LogThisCatchButton(p, loggedId, species) }
                }
                photo != null || busy || error != null -> Column(Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    // Large photo while checking it; with a result it moves into the result card as a thumbnail.
                    photo?.let {
                        Image(it.asImageBitmap(), contentDescription = "Selected photo",
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 260.dp)
                                .clip(MaterialTheme.shapes.extraLarge),
                            contentScale = ContentScale.Crop)
                    }
                    if (busy) {
                        // DenseNet121 takes a moment, so say what is happening (inference runs off the main thread).
                        IsdaCard {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                                Text("Identifying...", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            }
                        }
                    }
                    error?.let { ErrorCard(it) }
                }
                else -> EmptyState()
            }
        }
        // Full-width and stacked, so each label stays on one line on a small phone. At the bottom, near the thumb.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openCamera() }, enabled = ready && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(painterResource(R.drawable.ic_camera), contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Take photo", maxLines = 1)
            }
            OutlinedButton(onClick = { openGallery() }, enabled = ready && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
                Icon(painterResource(R.drawable.ic_gallery), contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("From gallery", maxLines = 1)
            }
        }
    }
}

/**
 * Shown before the first photo: an illustration and tips for a photo the model can read well. The tips are
 * measured first; the illustration gets only the height that is left (up to 120 dp) and disappears on very short
 * screens or with a very large font, so the card always fits without scrolling.
 */
@Composable
private fun EmptyState() {
    IsdaCard(Modifier.fillMaxHeight()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.identify_empty), contentDescription = null,
                modifier = Modifier.heightIn(max = 120.dp), contentScale = ContentScale.Fit)
        }
        Text("Tips for a good photo", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        PHOTO_TIPS.forEach { tip ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = TealText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tip, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text("Works offline. Your photo stays on this phone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val PHOTO_TIPS = listOf(
    "One fish, side view",
    "Fill the frame with the fish",
    "Good light, no shadows",
    "Hold steady, tap to focus",
)

@Composable
private fun ErrorCard(message: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Row(Modifier.padding(Space.card), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text(message)
        }
    }
}

@Composable
private fun ResultCard(
    p: Prediction,
    photo: Bitmap?,
    species: SpeciesRepository?,
    advisories: List<Advisory>,
    sharpness: Double?,
    logButton: @Composable () -> Unit,
) {
    val primary = p.primary
    // "Not sure" gets its own amber card with a thick border, so it never looks like a confident answer.
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (primary == null) NotSureContainer else MaterialTheme.colorScheme.surface,
            contentColor = if (primary == null) OnNotSure else MaterialTheme.colorScheme.onSurface,
        ),
        border = if (primary == null) BorderStroke(2.dp, NotSureBorder)
            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                photo?.let {
                    Image(it.asImageBitmap(), contentDescription = "Selected photo",
                        modifier = Modifier.size(84.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (primary != null) {
                        Text(primary.label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        Badge("Confidence: ${pct(primary.probability)}", container = MaterialTheme.colorScheme.tertiaryContainer,
                            content = MaterialTheme.colorScheme.onTertiaryContainer, icon = null)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = NotSureBorder)
                            Spacer(Modifier.width(6.dp))
                            Text("Not sure", style = MaterialTheme.typography.headlineSmall)
                        }
                        Text("Best guess: ${p.top.label} (${pct(p.top.probability)})", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (primary != null) {
                // Match by name, never by model output position (labels.txt is A–Z; species ids are stable).
                val info = species?.byName(primary.label)
                if (info == null) {
                    Text("Details coming soon", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    if (info.localNames.isNotEmpty()) Text("Local names: ${info.localNames.joinToString()}")
                    if (info.scientificName.isNotBlank()) {
                        Text(info.scientificName, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (info.advisoryType != "none") AdvisoryBanner(info.advisoryType, info.advisoryText)
                    ConservationCard(info)   // threatened species only; nothing for not_set
                }
            } else {
                Text("Try a clearer photo: side view, good light, no blur.")
            }
            // p.top is the primary result when confident, and the best guess otherwise.
            if (p.top.label in SNAKEHEAD_LABELS) {
                Text(SNAKEHEAD_NOTE, style = MaterialTheme.typography.bodySmall)
            }
            logButton()
            // Admin advisories for this species, matched by its stable id (info.index), not the model index.
            primary?.let { species?.byName(it.label) }?.let { info ->
                Advisories.forSpecies(advisories, info.index).forEach { AdvisoryCard(it) }
            }
            if (p.alternatives.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SectionLabel("Other possible species")
                p.alternatives.forEach {
                    Row {
                        Text(it.label, Modifier.weight(1f))
                        Text(pct(it.probability), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // Timing and sharpness are for the team (debug builds); fishers see only that it ran offline.
            Text(if (BuildConfig.DEBUG) "Identified on this phone in ${p.inferenceMs} ms (no internet needed)"
                else "Identified on this phone (no internet needed)",
                style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.85f))
            // For calibrating the blur threshold (Step 6b). Debug builds only.
            if (BuildConfig.DEBUG) sharpness?.let {
                Text("Photo sharpness: %.0f (blur limit %.0f)".format(it, BlurCheck.MIN_SHARPNESS),
                    style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.85f))
            }
        }
    }
}

/** The species' own advisory from species.json (e.g. invasive). Red, so it stays obvious. */
@Composable
private fun AdvisoryBanner(type: String, text: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Badge("Advisory: ${type.replaceFirstChar { it.uppercase() }} species")
            if (text.isNotBlank()) Text(text)
        }
    }
}

private val SNAKEHEAD_LABELS = setOf("Mudfish", "Snakehead")
private const val SNAKEHEAD_NOTE = "Note: Mudfish (dalag, Channa striata) is itself a snakehead. " +
    "The app may mix up Mudfish and Snakehead, so check the fish's local name."

private fun pct(x: Float) = "%.0f%%".format(x * 100)

private fun photoUri(context: Context): Uri {
    val dir = File(context.cacheDir, "photos").apply { mkdirs() }
    val file = File(dir, "capture.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

/** Decodes with EXIF rotation applied, downsampled to at most 1024 px to save memory. */
private fun decode(context: Context, uri: Uri): Bitmap {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > 1024) {
            val s = 1024f / longest
            decoder.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
        }
    }
}
