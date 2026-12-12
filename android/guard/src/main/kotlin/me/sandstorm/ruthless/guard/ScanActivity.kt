package me.sandstorm.ruthless.guard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "GuardScan"

/**
 * Scans the pairing QR code from the Admin panel (plan step 11b) and pairs the same way the adb broadcast does
 * ([ProvisionReceiver.provision]). Only opened while the Guard is not paired. The model is bundled with the app, so it
 * needs no Google Play services.
 */
class ScanActivity : ComponentActivity() {
    private var state by mutableStateOf<ScanState>(ScanState.NeedsCamera)

    /** Set while a code is being used, so the camera's next frames don't pair twice. */
    private val busy = AtomicBoolean(false)
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        state = if (granted) ScanState.Scanning() else ScanState.CameraDenied
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (GuardStore(this).pairing != null) return finish()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) state = ScanState.Scanning() else askCamera.launch(Manifest.permission.CAMERA)
        setContent { GuardTheme { ScanScreen() } }
    }

    override fun onDestroy() {
        scanner.close()
        analysisExecutor.shutdown()
        super.onDestroy()
    }

    /** A frame's QR code text arrived. Anything that isn't a Ruthless pairing code only changes the hint. */
    private fun onCode(text: String) {
        val code = parsePairingCode(text)
        if (code == null) {
            if (state is ScanState.Scanning) state = ScanState.Scanning("That is not a Ruthless pairing code.")
            return
        }
        if (!busy.compareAndSet(false, true)) return
        state = ScanState.Pairing
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    ProvisionReceiver.provision(applicationContext, code.server, code.token, force = false, servers = code.servers, key = code.key)
                } catch (e: Exception) {
                    Log.w(TAG, "Pairing failed", e)
                    "FAILED: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            Log.i(TAG, result)
            if (result.startsWith("OK")) {
                finish()
            } else {
                state = ScanState.Failed(result.removePrefix("FAILED: "))
                busy.set(false)
            }
        }
    }

    @Composable
    private fun ScanScreen() {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize()) {
                if (state is ScanState.Scanning || state == ScanState.Pairing) Camera()
                Column(
                    Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Message(state)
                    TextButton(onClick = { finish() }) { Text("Cancel") }
                }
                if (state is ScanState.CameraDenied) {
                    Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) }, modifier = Modifier.align(Alignment.Center)) { Text("Allow camera") }
                }
                if (state is ScanState.Failed) {
                    Button(onClick = { state = ScanState.Scanning() }, modifier = Modifier.align(Alignment.Center)) { Text("Scan again") }
                }
            }
        }
    }

    @Composable
    private fun Message(state: ScanState) {
        val text = when (state) {
            ScanState.NeedsCamera -> "Waiting for camera access."
            ScanState.CameraDenied -> "The camera is needed to scan the pairing code."
            is ScanState.Scanning -> state.hint ?: "Point the camera at the pairing QR code in the Admin panel."
            ScanState.Pairing -> "Pairing."
            is ScanState.Failed -> "Could not pair: ${state.reason}"
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f)) {
            Text(text, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
    }

    /** The camera preview, with every frame read for a QR code. */
    @Composable
    private fun Camera() {
        val context = LocalContext.current
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).also { view ->
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        analysis.setAnalyzer(analysisExecutor) { frame ->
                            val media = frame.image
                            if (media == null || busy.get()) return@setAnalyzer frame.close()
                            scanner.process(InputImage.fromMediaImage(media, frame.imageInfo.rotationDegrees))
                                .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let { text -> runOnUiThread { onCode(text) } } }
                                .addOnCompleteListener { frame.close() }
                        }
                        val provider = future.get()
                        provider.unbindAll()
                        provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    }, ContextCompat.getMainExecutor(context))
                }
            },
        )
    }
}

private sealed interface ScanState {
    data object NeedsCamera : ScanState
    data object CameraDenied : ScanState
    data class Scanning(val hint: String? = null) : ScanState
    data object Pairing : ScanState
    data class Failed(val reason: String) : ScanState
}
