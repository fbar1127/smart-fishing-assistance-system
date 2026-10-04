package com.isdayou.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.log.LogRepository
import com.isdayou.app.log.LogThisCatchButton
import com.isdayou.app.ml.BlurCheck
import com.isdayou.app.ml.FishClassifier
import com.isdayou.app.ml.Prediction
import com.isdayou.app.sync.Advisory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun IdentifyScreen(classifier: Result<FishClassifier>, species: SpeciesRepository?) {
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
        val model = classifier.getOrElse {
            error = "Model not loaded: ${it.message}\nCopy species_classifier.tflite and labels.txt into app/src/main/assets."
            return
        }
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
                    identify(model, bmp)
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
                    val model = classifier.getOrNull()
                    val bmp = photo
                    if (model != null && bmp != null) identify(model, bmp)
                }) { Text("Continue anyway") }
            },
        )
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Identify a fish", style = MaterialTheme.typography.headlineSmall)
        Text("Photograph one fish, side view, filling most of the frame.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openCamera() }, enabled = !busy) { Text("Take photo") }
            OutlinedButton(onClick = { openGallery() }, enabled = !busy) { Text("From gallery") }
        }
        photo?.let {
            Image(it.asImageBitmap(), contentDescription = "Selected photo",
                modifier = Modifier.fillMaxWidth().height(240.dp), contentScale = ContentScale.Crop)
        }
        if (busy) {
            // DenseNet121 takes longer than the old model, so say what is happening (inference runs off the main thread).
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text("Identifying...")
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let {
            ResultCard(it, species, advisories, sharpness)
            LogThisCatchButton(it, loggedId, species)
        }
    }
}

@Composable
private fun ResultCard(p: Prediction, species: SpeciesRepository?, advisories: List<Advisory>, sharpness: Double?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val primary = p.primary
            if (primary != null) {
                // Match by name, never by model output position (labels.txt is A–Z; species ids are stable).
                val info = species?.byName(primary.label)
                Text(primary.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Confidence: ${pct(primary.probability)}")
                if (info == null) {
                    Text("Details coming soon", style = MaterialTheme.typography.bodySmall)
                } else {
                    if (info.localNames.isNotEmpty()) Text("Local names: ${info.localNames.joinToString()}")
                    if (info.scientificName.isNotBlank()) Text(info.scientificName, style = MaterialTheme.typography.bodySmall)
                    if (info.advisoryType != "none") AdvisoryBanner(info.advisoryType, info.advisoryText)
                    // Admin advisories for this species, matched by its stable id (info.index), not the model index.
                    Advisories.forSpecies(advisories, info.index).forEach { AdvisoryCard(it) }
                }
            } else {
                Text("Not sure", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Best guess: ${p.top.label} (${pct(p.top.probability)}). Try a clearer photo: side view, good light, no blur.")
            }
            // p.top is the primary result when confident, and the best guess otherwise.
            if (p.top.label in SNAKEHEAD_LABELS) {
                Text(SNAKEHEAD_NOTE, style = MaterialTheme.typography.bodySmall)
            }
            if (p.alternatives.isNotEmpty()) {
                Text("Other possible species:", fontWeight = FontWeight.SemiBold)
                p.alternatives.forEach { Text("• ${it.label} — ${pct(it.probability)}") }
            }
            Text("Identified on this phone in ${p.inferenceMs} ms (no internet needed)",
                style = MaterialTheme.typography.bodySmall)
            // Temporary, for calibrating the blur threshold (Step 6b). Remove before the demo.
            sharpness?.let {
                Text("Photo sharpness: %.0f (blur limit %.0f)".format(it, BlurCheck.MIN_SHARPNESS),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun AdvisoryBanner(type: String, text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text("Advisory: ${type.replaceFirstChar { it.uppercase() }} species", fontWeight = FontWeight.Bold)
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
