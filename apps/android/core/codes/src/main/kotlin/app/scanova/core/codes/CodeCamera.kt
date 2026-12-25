package app.scanova.core.codes

import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.scanova.core.common.log.ScanovaLog
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Which codes the camera looks for. */
enum class CodeKind { QR, ANY }

/**
 * Live camera preview that reports every code it sees, each once. Frames are
 * analysed in memory by ML Kit's bundled (offline) model; nothing is saved.
 */
@Composable
internal fun CodeCamera(
    kind: CodeKind,
    onCode: (ScannedCode) -> Unit,
    onCameraError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCode by rememberUpdatedState(onCode)
    val currentOnError by rememberUpdatedState(onCameraError)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner, kind) {
        val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
        val formats = if (kind == CodeKind.QR) Barcode.FORMAT_QR_CODE else Barcode.FORMAT_ALL_FORMATS
        val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(formats).build())
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false

        providerFuture.addListener(
            {
                if (disposed) return@addListener
                try {
                    val cameraProvider = providerFuture.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analysisExecutor, CodeAnalyzer(scanner) { currentOnCode(it) })
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                } catch (e: Exception) {
                    // Camera start-up fails in many device-specific ways (in use, disabled by policy).
                    ScanovaLog.warn(TAG, "code_camera_start_failed", e)
                    currentOnError()
                }
            },
            ContextCompat.getMainExecutor(context),
        )

        onDispose {
            disposed = true
            provider?.unbindAll()
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

private class CodeAnalyzer(
    private val scanner: BarcodeScanner,
    private val onCode: (ScannedCode) -> Unit,
) : ImageAnalysis.Analyzer {

    private var lastReported: String? = null

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { barcodes ->
                val code = barcodes.firstNotNullOfOrNull { it.toScannedCode() }
                // Report each distinct code once, not thirty times a second.
                if (code != null && code.raw != lastReported) {
                    lastReported = code.raw
                    onCode(code)
                }
            }
            // The frame must be released whatever happens, or the camera stalls.
            .addOnCompleteListener { imageProxy.close() }
    }
}

/** Null when the code holds bytes that are not text. */
private fun Barcode.toScannedCode(): ScannedCode? {
    val raw = rawValue?.takeIf { it.isNotBlank() } ?: return null
    return when (valueType) {
        Barcode.TYPE_URL -> linkOrText(raw, url?.url ?: raw)
        Barcode.TYPE_WIFI -> wifi?.let { network ->
            ScannedCode.Wifi(
                raw = raw,
                network = network.ssid.orEmpty(),
                password = network.password.orEmpty(),
                security = when (network.encryptionType) {
                    Barcode.WiFi.TYPE_OPEN -> WifiSecurity.OPEN
                    Barcode.WiFi.TYPE_WEP -> WifiSecurity.WEP
                    else -> WifiSecurity.WPA
                },
            )
        }
        Barcode.TYPE_CONTACT_INFO -> contactInfo?.let { contact ->
            ScannedCode.Contact(
                raw = raw,
                name = contact.name?.formattedName.orEmpty(),
                organization = contact.organization.orEmpty(),
                phones = contact.phones.mapNotNull { it.number },
                emails = contact.emails.mapNotNull { it.address },
            )
        }
        Barcode.TYPE_PHONE -> phone?.number?.let { ScannedCode.Phone(raw, it) }
        Barcode.TYPE_EMAIL -> email?.address?.let { address ->
            ScannedCode.Email(raw, address, email?.subject.orEmpty(), email?.body.orEmpty())
        }
        Barcode.TYPE_PRODUCT, Barcode.TYPE_ISBN -> ScannedCode.Product(raw)
        else -> null
    } ?: ScannedCode.Text(raw)
}

private const val TAG = "CodeCamera"
