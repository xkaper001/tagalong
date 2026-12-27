package dev.xkaper.tagalong.feature.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.WriterException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject

/** The squares of a QR code, without the quiet zone. */
class QrGrid(val size: Int, private val on: BooleanArray) {
    operator fun get(x: Int, y: Int) = on[y * size + x]
    /** The three big corner marks are drawn as one piece each. */
    fun isCorner(x: Int, y: Int) = (x < 7 && y < 7) || (x >= size - 7 && y < 7) || (x < 7 && y >= size - 7)

    companion object {
        /** Null when the text is too long for a QR code. */
        fun of(text: String): QrGrid? = try {
            val m = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
            QrGrid(m.width, BooleanArray(m.width * m.height) { m.get(it % m.width, it / m.width).toInt() == 1 })
        } catch (_: WriterException) { null } catch (_: IllegalArgumentException) { null }
    }
}

object QrReader {
    /** Reads one QR code from a grey picture. Everything happens on the phone. */
    fun read(gray: ByteArray, stride: Int, width: Int, height: Int): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(gray, stride, height, 0, 0, width, height, false))), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (_: ReaderException) { null } catch (_: IllegalArgumentException) { null }
}

/** A picture of the code, dark on white with the quiet zone readers need. */
fun QrGrid.toBitmap(cell: Int = 24): Bitmap {
    val side = (size + 8) * cell
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bitmap)
    c.drawColor(android.graphics.Color.WHITE)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00210F.toInt() }
    val u = cell.toFloat()
    for (y in 0 until size) for (x in 0 until size) if (this[x, y] && !isCorner(x, y)) c.drawCircle((x + 4.5f) * u, (y + 4.5f) * u, u * 0.47f, p)
    for ((x, y) in listOf(0 to 0, size - 7 to 0, 0 to size - 7)) {
        val l = (x + 4) * u; val t = (y + 4) * u
        p.style = Paint.Style.STROKE; p.strokeWidth = u
        c.drawRoundRect(RectF(l + u / 2, t + u / 2, l + 6.5f * u, t + 6.5f * u), u * 1.8f, u * 1.8f, p)
        p.style = Paint.Style.FILL
        c.drawRoundRect(RectF(l + 2 * u, t + 2 * u, l + 5 * u, t + 5 * u), u * 0.7f, u * 0.7f, p)
    }
    return bitmap
}

data class QrSource(val type: RecordType, val summary: String, val text: String, val secret: Boolean)
data class QrUi(val name: String = "", val sources: List<QrSource> = emptyList(), val chosen: Int = 0) { val current get() = sources.getOrNull(chosen) ?: sources.firstOrNull() }

@HiltViewModel
class QrViewModel @Inject constructor(private val desk: ScanDesk, @ApplicationContext private val context: Context) : ViewModel() {
    private val chosen = MutableStateFlow(0)
    private fun sources(records: List<NdefRecord>) = records.mapNotNull { r -> RecordCodec.decode(r)?.let { d -> QrContent.fromRecord(r)?.let { QrSource(d.type, RecordCodec.summary(d), it, d.type == RecordType.Wifi && d[FieldId.Password].isNotEmpty()) } } }

    /** What is being built wins over the tag that was read last. */
    val ui: StateFlow<QrUi> = combine(desk.build, desk.current, chosen) { b, t, c ->
        val built = sources(b.drafts.filter { RecordCodec.problems(it).isEmpty() }.map(RecordCodec::encode))
        if (built.isNotEmpty() && b.editingUid == null) QrUi("", built, c) else QrUi(t?.name.orEmpty(), sources(t?.snapshot?.records.orEmpty()), c)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QrUi())

    fun choose(i: Int) { chosen.value = i }
    private fun png(text: String): ByteArray? = QrGrid.of(text)?.toBitmap()?.let { b -> ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
    fun save(uri: Uri) { viewModelScope.launch { val s = ui.value.current ?: return@launch; withContext(Dispatchers.Default) { png(s.text) }?.let { context.writeFile(uri, it) } } }
    fun share(then: (Intent) -> Unit) { viewModelScope.launch {
        val s = ui.value.current ?: return@launch
        val uri = withContext(Dispatchers.IO) { png(s.text)?.let { bytes -> File(context.cacheDir, "qr").apply { mkdirs() }.resolve("qr-code.png").also { it.writeBytes(bytes) }.let { FileProvider.getUriForFile(context, context.packageName + ".shared", it) } } } ?: return@launch
        then(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also { it.clipData = android.content.ClipData.newRawUri(null, uri) }, null))
    } }

    /** Fills an open "From a QR code" record, or starts a new tag. True when the builder is already open below. */
    fun scanned(text: String): Boolean {
        val draft = QrContent.toDraft(text)
        val b = desk.build.value
        val waiting = b.drafts.getOrNull(b.selected)?.type == RecordType.FromQr
        desk.edit { if (waiting) it.copy(drafts = it.drafts.mapIndexed { i, d -> if (i == it.selected) draft else d }) else Build(listOf(draft)) }
        return waiting
    }
}

@Composable
fun QrRoute(toTag: Boolean, vm: QrViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { it?.let(vm::save) }
    QrScreen(ui, toTag, { nav.back() }, vm::choose, { save.launch("qr-code.png") }, { vm.share { context.startActivity(it) } }, { nav.open(Route.QrCamera) }) { nav.open(Route.Write) }
}

@Composable
fun QrScreen(ui: QrUi, toTag: Boolean = false, onBack: () -> Unit = {}, onChoose: (Int) -> Unit = {}, onSave: () -> Unit = {}, onShare: () -> Unit = {}, onCamera: () -> Unit = {}, onWrite: () -> Unit = {}) {
    var mode by rememberSaveable { mutableIntStateOf(if (toTag) 1 else 0) }
    val s = ui.current
    val grid = remember(s?.text) { s?.let { QrGrid.of(it.text) } }
    ToolScreen(
        stringResource(R.string.swap_formats), onBack, spacing = 14.dp, actions = { if (mode == 0 && grid != null) RoundButton(D.drawable.ic_share, stringResource(D.string.share), onShare) },
        bottom = { if (mode == 1) BigButton(stringResource(R.string.open_camera), onCamera, Modifier.fillMaxWidth(), D.drawable.ic_photo_camera) else BigButton(stringResource(R.string.save_image), onSave, Modifier.fillMaxWidth(), D.drawable.ic_save, enabled = grid != null) },
    ) {
        ConnectedButtons(listOf(stringResource(R.string.tag_to_qr), stringResource(R.string.qr_to_tag)), mode, { mode = it })
        if (mode == 1) EmptyState(D.drawable.ic_qr_code_2, stringResource(R.string.scan_qr), stringResource(R.string.scan_qr_text), form = Form.Featured, tone = Tones.mint)
        else if (s == null) EmptyState(D.drawable.ic_qr_code_2, stringResource(R.string.no_qr), stringResource(R.string.no_qr_text), form = Form.Featured, tone = Tones.mint)
        else if (grid == null) Note(stringResource(R.string.qr_too_long), tone = Tones.yellow)
        else {
            val x = Tagalong.extra
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(48.dp)).background(x.primaryStrong), Alignment.Center) {
                FormBox(Form.Featured, x.barMint, Modifier.matchParentSize().graphicsLayer { scaleX = 1.22f; scaleY = 1.22f })
                val label = stringResource(R.string.qr_of, s.summary)
                Canvas(Modifier.padding(30.dp).widthIn(max = 330.dp).fillMaxWidth().aspectRatio(1f).background(Color.White, RoundedCornerShape(40.dp)).padding(24.dp).semantics { contentDescription = label }) { drawQr(grid) }
            }
            Column(Modifier.padding(horizontal = 4.dp)) { Text(if (ui.name.isBlank()) stringResource(s.type.look.label) else stringResource(R.string.x_from_y, stringResource(s.type.look.label), ui.name), style = Type.button); Text(s.summary, style = Type.body, color = Tagalong.colors.onSurfaceVariant) }
            if (s.secret) Note(stringResource(R.string.qr_password))
            if (ui.sources.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { ui.sources.forEachIndexed { i, o -> PillButton(stringResource(o.type.look.label), { onChoose(i) }, icon = o.type.icon, tone = if (o == s) Tones.primary else Tones.quiet) } }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawQr(g: QrGrid) {
    val u = size.width / g.size
    val ink = Color(0xFF00210F)
    for (y in 0 until g.size) for (x in 0 until g.size) if (g[x, y] && !g.isCorner(x, y)) drawCircle(ink, u * 0.47f, Offset((x + 0.5f) * u, (y + 0.5f) * u))
    for ((x, y) in listOf(0 to 0, g.size - 7 to 0, 0 to g.size - 7)) {
        val o = Offset(x * u, y * u)
        drawRoundRect(ink, o + Offset(u / 2, u / 2), Size(6 * u, 6 * u), CornerRadius(u * 1.8f), Stroke(u))
        drawRoundRect(ink, o + Offset(2 * u, 2 * u), Size(3 * u, 3 * u), CornerRadius(u * 0.7f))
    }
}

/** Android remembers a "no". After a second one only its settings page can undo it. */
enum class CameraAccess { Asking, Allowed, Denied }

@Composable
fun QrCameraRoute(vm: QrViewModel = hiltViewModel()) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var access by remember { mutableStateOf(if (allowed()) CameraAccess.Allowed else CameraAccess.Asking) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { access = if (it) CameraAccess.Allowed else CameraAccess.Denied }
    LaunchedEffect(Unit) { if (access == CameraAccess.Asking) ask.launch(Manifest.permission.CAMERA) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { if (allowed()) access = CameraAccess.Allowed; onPauseOrDispose { } }
    var done by remember { mutableStateOf(false) }
    QrCameraScreen(access, { nav.back() }, { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) } }) {
        CameraView { text -> if (!done) { done = true; if (vm.scanned(text)) nav.back() else nav.replace(Route.Compose()) } }
    }
}

@Composable
fun QrCameraScreen(access: CameraAccess, onBack: () -> Unit = {}, onSettings: () -> Unit = {}, camera: @Composable () -> Unit = {}) {
    ToolScreen(stringResource(R.string.point_at_it), onBack, headlineSize = androidx.compose.ui.unit.TextUnit(44f, androidx.compose.ui.unit.TextUnitType.Sp), spacing = 14.dp) {
        if (access == CameraAccess.Denied) EmptyState(D.drawable.ic_photo_camera, stringResource(R.string.no_camera), stringResource(R.string.no_camera_text), form = Form.Moment, tone = Tones.pink) { PillButton(stringResource(R.string.open_settings), onSettings, tone = Tones.primary) }
        else {
            Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(48.dp)).background(Tagalong.extra.deep), Alignment.Center) { if (access == CameraAccess.Allowed) camera() }
            Text(stringResource(R.string.camera_text), Modifier.padding(horizontal = 4.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CameraView(onText: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val found by rememberUpdatedState(onText)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        val provider = ProcessCameraProvider.awaitInstance(context)
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val main = ContextCompat.getMainExecutor(context)
        analysis.setAnalyzer(worker) { image -> image.use { read(it) }?.let { text -> main.execute { found(text) } } }
        try {
            val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            runCatching { provider.bindToLifecycle(owner, selector, preview, analysis) }
            kotlinx.coroutines.awaitCancellation()
        } finally { provider.unbind(preview, analysis); worker.shutdown() }
    }
    request?.let { CameraXViewfinder(it, Modifier.fillMaxSize()) }
}

private fun read(image: ImageProxy): String? {
    val plane = image.planes[0]
    val bytes = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
    if (bytes.size < plane.rowStride * (image.height - 1) + image.width) return null
    return QrReader.read(bytes.copyOf(maxOf(bytes.size, plane.rowStride * image.height)), plane.rowStride, image.width, image.height)
}
