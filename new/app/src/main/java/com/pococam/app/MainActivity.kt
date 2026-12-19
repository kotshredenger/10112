package com.pococam.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalCamera2Interop::class)
class MainActivity : AppCompatActivity() {

    enum class Mode(val label: String) {
        VIDEO("ВИДЕО"), PHOTO("ФОТО"), PORTRAIT("ПОРТРЕТ"), NIGHT("НОЧЬ"), PRO("PRO")
    }

    enum class Param { EV, ISO, SHUTTER, WB, FOCUS }

    private class Wb(val label: String, val mode: Int)

    private val wbList = listOf(
        Wb("AUTO", CaptureRequest.CONTROL_AWB_MODE_AUTO),
        Wb("Лампа", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
        Wb("Тёпл.люм", CaptureRequest.CONTROL_AWB_MODE_WARM_FLUORESCENT),
        Wb("Люм.", CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT),
        Wb("Солнце", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
        Wb("Облачно", CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
        Wb("Сумерки", CaptureRequest.CONTROL_AWB_MODE_TWILIGHT),
        Wb("Тень", CaptureRequest.CONTROL_AWB_MODE_SHADE)
    )

    private val accent = Color.parseColor("#FFC83D")
    private val mainHandler = Handler(Looper.getMainLooper())

    // ---- Views ----
    private lateinit var previewContainer: View
    private lateinit var previewView: PreviewView
    private lateinit var gridView: GridLevelView
    private lateinit var histogram: HistogramView
    private lateinit var focusRing: ImageView
    private lateinit var flashOverlay: View
    private lateinit var countdownText: TextView
    private lateinit var recText: TextView
    private lateinit var zoomLabel: TextView
    private lateinit var flashBtn: ImageView
    private lateinit var timerBtn: TextView
    private lateinit var ratioBtn: TextView
    private lateinit var gridBtn: ImageView
    private lateinit var settingsBtn: ImageView
    private lateinit var bottomArea: View
    private lateinit var proPanel: View
    private lateinit var proSlider: SeekBar
    private lateinit var proTypeBtn: TextView
    private lateinit var proSliderRow: View
    private lateinit var autoBtn: TextView
    private lateinit var zoomRow: LinearLayout
    private lateinit var modeRow: SwipeLinearLayout
    private lateinit var thumbBtn: ImageView
    private lateinit var shutterBtn: ImageView
    private lateinit var flipBtn: ImageView
    private lateinit var chips: Map<Param, TextView>

    private lateinit var prefs: SharedPreferences

    // ---- Camera ----
    private var cameraProvider: ProcessCameraProvider? = null
    private var extensions: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var zoomLive: LiveData<ZoomState>? = null
    private val zoomObserver = Observer<ZoomState> { onZoomChanged(it.zoomRatio) }

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var mode = Mode.PHOTO
    private var proVideo = false // внутри PRO: снимать видео вместо фото
    private var availableModes = listOf(Mode.VIDEO, Mode.PHOTO, Mode.PRO)
    private var ratio169 = false
    private var flash = 0 // 0 выкл, 1 авто, 2 вкл, 3 фонарик
    private var timerSec = 0
    private var gridState = 0 // 0 нет, 1 сетка, 2 сетка + уровень
    private var videoQualities: List<Quality> = emptyList()
    private var videoQualityIdx = 0
    private var wantedQuality: Quality? = Quality.FHD

    // ---- Выбор физической камеры (основная / широкоугольная / телефото / макро) ----
    private class BackCam(val id: String, val eq: Float, val macro: Boolean)
    private class ZChip(val label: String, val camId: String?, val zoom: Float, val sort: Float)

    private var backCamId: String? = null // null = основная камера по умолчанию
    private var backCams: List<BackCam> = emptyList()
    private var mainBackId: String? = null
    private var mainMinZoom = 1f
    private var mainMaxZoom = 1f
    private var pendingZoom: Float? = null
    private var modesFinal = false

    // ---- Pro state ----
    private var selectedParam = Param.ISO
    private var isoRange: Range<Int>? = null
    private var expRange: Range<Long>? = null
    private var minFocusDist = 0f
    private var evRange = Range(0, 0)
    private var evStep = 0f
    private var evIdx = 0
    private var isoAuto = true
    private var isoVal = 100
    private var shutterAuto = true
    private var expVal = 10_000_000L
    private var wbIdx = 0
    private var focusAuto = true
    private var focusPos = 0 // 0..100
    private var updatingSlider = false
    private var boostRange: Range<Int>? = null
    private var proExpanded = true
    private val collapseRunnable = Runnable { setProExpanded(false) }

    @Volatile private var lastIso = 100
    @Volatile private var lastExp = 10_000_000L
    @Volatile private var lastFocus = 0f

    // ---- Misc ----
    private var lastUri: Uri? = null
    private var counting = false
    private var recStartTime = 0L
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastHistTime = 0L
    private var sensorManager: SensorManager? = null
    private var orientationListener: OrientationEventListener? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.CAMERA] == true) {
                startCamera()
            } else {
                Toast.makeText(this, "Нужно разрешение на камеру", Toast.LENGTH_LONG).show()
            }
        }

    private val captureCb = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { lastIso = it }
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { lastExp = it }
            result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { lastFocus = it }
        }
    }

    // =====================================================================
    //  Жизненный цикл
    // =====================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("cam", MODE_PRIVATE)
        loadState()
        bindViews()
        applyGridState()
        setupUi()
        if (mode == Mode.PRO) setProExpanded(true)
        setupGestures()
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val rot = when {
                    o >= 315 || o < 45 -> Surface.ROTATION_0
                    o in 45..134 -> Surface.ROTATION_270
                    o in 135..224 -> Surface.ROTATION_180
                    else -> Surface.ROTATION_90
                }
                imageCapture?.targetRotation = rot
                videoCapture?.targetRotation = rot
            }
        }

        prefs.getString("lastUri", null)?.let {
            lastUri = Uri.parse(it)
            updateThumb(lastUri!!)
        }

        if (hasPermission(Manifest.permission.CAMERA)) {
            startCamera()
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshThumb()
        if (orientationListener?.canDetectOrientation() == true) orientationListener?.enable()
        registerLevelSensor()
    }

    override fun onPause() {
        super.onPause()
        saveState()
        orientationListener?.disable()
        sensorManager?.unregisterListener(levelListener)
    }

    override fun onStop() {
        super.onStop()
        saveState()
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.shutdown()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            prefs.getBoolean("volShutter", true)
        ) {
            if (event.repeatCount == 0) shutterBtn.performClick()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // =====================================================================
    //  Запоминание настроек
    // =====================================================================

    private fun qualityName(q: Quality?): String? = when (q) {
        Quality.UHD -> "UHD"
        Quality.FHD -> "FHD"
        Quality.HD -> "HD"
        Quality.SD -> "SD"
        else -> null
    }

    private fun qualityFromName(n: String?): Quality? = when (n) {
        "UHD" -> Quality.UHD
        "FHD" -> Quality.FHD
        "HD" -> Quality.HD
        "SD" -> Quality.SD
        else -> null
    }

    private fun saveState() {
        prefs.edit()
            .putString("s_mode", mode.name)
            .putBoolean("s_proVideo", proVideo)
            .putBoolean("s_r169", ratio169)
            .putInt("s_flash", if (flash == 3) 0 else flash)
            .putInt("s_timer", timerSec)
            .putInt("s_grid", gridState)
            .putInt("s_lens", lensFacing)
            .putString("s_cam", backCamId)
            .putString("s_vq", qualityName(wantedQuality))
            .putBoolean("s_isoAuto", isoAuto)
            .putInt("s_iso", isoVal)
            .putBoolean("s_shAuto", shutterAuto)
            .putLong("s_exp", expVal)
            .putInt("s_wb", wbIdx)
            .putBoolean("s_afAuto", focusAuto)
            .putInt("s_focus", focusPos)
            .putInt("s_ev", evIdx)
            .putString("s_param", selectedParam.name)
            .apply()
    }

    private fun loadState() {
        mode = try { Mode.valueOf(prefs.getString("s_mode", null) ?: "PHOTO") } catch (_: Exception) { Mode.PHOTO }
        proVideo = prefs.getBoolean("s_proVideo", false)
        ratio169 = prefs.getBoolean("s_r169", false)
        flash = prefs.getInt("s_flash", 0).coerceIn(0, 2)
        timerSec = prefs.getInt("s_timer", 0)
        gridState = prefs.getInt("s_grid", 0).coerceIn(0, 2)
        lensFacing = if (prefs.getInt("s_lens", CameraSelector.LENS_FACING_BACK) == CameraSelector.LENS_FACING_FRONT)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        backCamId = prefs.getString("s_cam", null)
        wantedQuality = qualityFromName(prefs.getString("s_vq", null)) ?: Quality.FHD
        isoAuto = prefs.getBoolean("s_isoAuto", true)
        isoVal = prefs.getInt("s_iso", 100)
        shutterAuto = prefs.getBoolean("s_shAuto", true)
        expVal = prefs.getLong("s_exp", 10_000_000L)
        wbIdx = prefs.getInt("s_wb", 0).coerceIn(0, wbList.size - 1)
        focusAuto = prefs.getBoolean("s_afAuto", true)
        focusPos = prefs.getInt("s_focus", 0).coerceIn(0, 100)
        evIdx = prefs.getInt("s_ev", 0)
        selectedParam = try { Param.valueOf(prefs.getString("s_param", null) ?: "ISO") } catch (_: Exception) { Param.ISO }
        if (isVideo() && (flash == 1 || flash == 2)) flash = 0
    }

    private fun isVideo() = mode == Mode.VIDEO || (mode == Mode.PRO && proVideo)

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // =====================================================================
    //  UI
    // =====================================================================

    private fun bindViews() {
        previewContainer = findViewById(R.id.previewContainer)
        previewView = findViewById(R.id.previewView)
        gridView = findViewById(R.id.gridView)
        histogram = findViewById(R.id.histogram)
        focusRing = findViewById(R.id.focusRing)
        flashOverlay = findViewById(R.id.flashOverlay)
        countdownText = findViewById(R.id.countdownText)
        recText = findViewById(R.id.recText)
        zoomLabel = findViewById(R.id.zoomLabel)
        flashBtn = findViewById(R.id.flashBtn)
        timerBtn = findViewById(R.id.timerBtn)
        ratioBtn = findViewById(R.id.ratioBtn)
        gridBtn = findViewById(R.id.gridBtn)
        settingsBtn = findViewById(R.id.settingsBtn)
        bottomArea = findViewById(R.id.bottomArea)
        proPanel = findViewById(R.id.proPanel)
        proSlider = findViewById(R.id.proSlider)
        proTypeBtn = findViewById(R.id.proTypeBtn)
        proSliderRow = findViewById(R.id.proSliderRow)
        autoBtn = findViewById(R.id.autoBtn)
        zoomRow = findViewById(R.id.zoomRow)
        modeRow = findViewById(R.id.modeRow)
        thumbBtn = findViewById(R.id.thumbBtn)
        shutterBtn = findViewById(R.id.shutterBtn)
        flipBtn = findViewById(R.id.flipBtn)
        chips = mapOf(
            Param.EV to findViewById<TextView>(R.id.chipEv),
            Param.ISO to findViewById<TextView>(R.id.chipIso),
            Param.SHUTTER to findViewById<TextView>(R.id.chipShutter),
            Param.WB to findViewById<TextView>(R.id.chipWb),
            Param.FOCUS to findViewById<TextView>(R.id.chipFocus)
        )
    }

    private fun setupUi() {
        flashBtn.setOnClickListener { cycleFlash() }
        timerBtn.setOnClickListener {
            timerSec = when (timerSec) { 0 -> 3; 3 -> 5; 5 -> 10; else -> 0 }
            updateTopBar()
        }
        ratioBtn.setOnClickListener {
            if (recording != null) return@setOnClickListener
            if (isVideo()) {
                if (videoQualities.size > 1) {
                    videoQualityIdx = (videoQualityIdx + 1) % videoQualities.size
                    wantedQuality = videoQualities[videoQualityIdx]
                    bindUseCases()
                }
            } else {
                ratio169 = !ratio169
                bindUseCases()
            }
        }
        gridBtn.setOnClickListener {
            gridState = (gridState + 1) % 3
            applyGridState()
            updateTopBar()
        }
        settingsBtn.setOnClickListener { showSettings() }
        flipBtn.setOnClickListener {
            if (recording != null) return@setOnClickListener
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            flipBtn.animate().rotationBy(180f).setDuration(300).start()
            rebuildModes()
            bindUseCases()
        }
        shutterBtn.setOnClickListener { onShutter() }
        thumbBtn.setOnClickListener { openGallery() }

        // Pro
        chips.forEach { (p, v) -> v.setOnClickListener { selectParam(p); touchPro() } }
        autoBtn.setOnClickListener { resetSelectedParam(); restartCollapseTimer() }
        proTypeBtn.setOnClickListener {
            if (recording != null || counting) return@setOnClickListener
            proVideo = !proVideo
            if (isVideo() && (flash == 1 || flash == 2)) flash = 0
            updateModeUi()
            bindUseCases()
            restartCollapseTimer()
        }
        proSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && !updatingSlider) onSliderChanged(progress)
            }
            override fun onStartTrackingTouch(s: SeekBar) {
                mainHandler.removeCallbacks(collapseRunnable)
            }
            override fun onStopTrackingTouch(s: SeekBar) {
                restartCollapseTimer()
            }
        })

        modeRow.onSwipe = { dir ->
            if (recording == null) {
                val n = availableModes.indexOf(mode) + dir
                if (n in availableModes.indices) setMode(availableModes[n])
            }
        }

        rebuildModes()
        updateTopBar()
        updateModeUi()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val cam = camera ?: return true
                val z = cam.cameraInfo.zoomState.value ?: return true
                val r = (z.zoomRatio * d.scaleFactor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
                cam.cameraControl.setZoomRatio(r)
                return true
            }
        })
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                collapsePro()
                tapToFocus(e.x, e.y)
                return true
            }
        })
        previewView.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            if (!scale.isInProgress) detector.onTouchEvent(e)
            true
        }
    }

    private fun rebuildModes() {
        val provider = cameraProvider
        val ext = extensions
        val sel = baseSelector()
        val list = mutableListOf(Mode.VIDEO, Mode.PHOTO)
        if (provider != null && ext != null) {
            try {
                if (ext.isExtensionAvailable(sel, ExtensionMode.BOKEH)) list.add(Mode.PORTRAIT)
                if (ext.isExtensionAvailable(sel, ExtensionMode.NIGHT)) list.add(Mode.NIGHT)
            } catch (_: Exception) {
            }
        }
        list.add(Mode.PRO)
        availableModes = list
        if (mode !in availableModes && modesFinal) mode = Mode.PHOTO

        modeRow.removeAllViews()
        val dp = resources.displayMetrics.density
        availableModes.forEach { m ->
            val tv = TextView(this).apply {
                text = m.label
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
                setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
                tag = m
                setOnClickListener { setMode(m) }
            }
            modeRow.addView(
                tv,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        updateModeUi()
    }

    private fun setMode(m: Mode) {
        if (m == mode || recording != null) return
        mode = m
        if (isVideo() && (flash == 1 || flash == 2)) flash = 0
        updateModeUi()
        bindUseCases()
        if (mode == Mode.PRO) setProExpanded(true)
    }

    private fun setProExpanded(expanded: Boolean) {
        proExpanded = expanded
        mainHandler.removeCallbacks(collapseRunnable)
        proSliderRow.visibility = if (expanded) View.VISIBLE else View.GONE
        proTypeBtn.visibility = if (expanded) View.VISIBLE else View.GONE
        applyLayoutForRatio()
        if (expanded && mode == Mode.PRO) mainHandler.postDelayed(collapseRunnable, 3500)
    }

    private fun restartCollapseTimer() {
        if (mode != Mode.PRO) return
        mainHandler.removeCallbacks(collapseRunnable)
        mainHandler.postDelayed(collapseRunnable, 3500)
    }

    private fun touchPro() {
        if (mode == Mode.PRO) setProExpanded(true)
    }

    private fun collapsePro() {
        if (mode == Mode.PRO && proExpanded) setProExpanded(false)
    }

    private fun updateModeUi() {
        for (i in 0 until modeRow.childCount) {
            val tv = modeRow.getChildAt(i) as TextView
            tv.setTextColor(if (tv.tag == mode) accent else Color.WHITE)
        }
        proPanel.visibility = if (mode == Mode.PRO) View.VISIBLE else View.GONE
        proTypeBtn.text = "Снимать:  " + if (proVideo) "ВИДЕО" else "ФОТО"
        zoomRow.visibility = if (mode == Mode.PRO) View.GONE else View.VISIBLE
        updateShutterUi()
        updateTopBar()
        if (mode == Mode.PRO) {
            selectParam(selectedParam)
            updateChips()
        }
        val showHist = mode == Mode.PRO || (mode == Mode.PHOTO && prefs.getBoolean("hist", false))
        histogram.visibility = if (showHist) View.VISIBLE else View.GONE
        applyLayoutForRatio()
    }

    private fun effective169() = ratio169 || isVideo()

    private fun applyLayoutForRatio() {
        val lp = previewContainer.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        lp.dimensionRatio = if (effective169()) "H,9:16" else "H,3:4"
        previewContainer.layoutParams = lp
        bottomArea.setBackgroundColor(
            when {
                mode == Mode.PRO && proExpanded -> Color.parseColor("#E6000000")
                mode == Mode.PRO && effective169() -> Color.parseColor("#55000000")
                effective169() -> Color.parseColor("#66000000")
                else -> Color.BLACK
            }
        )
    }

    private fun updateShutterUi() {
        shutterBtn.setImageResource(
            when {
                isVideo() && recording != null -> R.drawable.bg_shutter_rec
                isVideo() -> R.drawable.bg_shutter_video
                else -> R.drawable.bg_shutter_photo
            }
        )
    }

    private fun updateTopBar() {
        // вспышка
        val hasFlash = camera?.cameraInfo?.hasFlashUnit() ?: true
        flashBtn.visibility = if (hasFlash) View.VISIBLE else View.INVISIBLE
        flashBtn.setImageResource(
            when (flash) {
                1 -> R.drawable.ic_flash_auto
                2 -> R.drawable.ic_flash_on
                3 -> R.drawable.ic_torch
                else -> R.drawable.ic_flash_off
            }
        )
        flashBtn.setColorFilter(if (flash == 0) Color.WHITE else accent)

        // таймер
        timerBtn.text = if (timerSec == 0) "" else "${timerSec}с"
        timerBtn.compoundDrawableTintList =
            ColorStateList.valueOf(if (timerSec == 0) Color.WHITE else accent)
        timerBtn.setTextColor(accent)

        // соотношение / качество видео
        ratioBtn.text = if (isVideo()) {
            val q = videoQualities.getOrNull(videoQualityIdx)
            when (q) {
                Quality.UHD -> "4K"
                Quality.FHD -> "FHD"
                Quality.HD -> "HD"
                Quality.SD -> "SD"
                else -> "—"
            }
        } else {
            if (ratio169) "16:9" else "4:3"
        }

        gridBtn.setColorFilter(if (gridState == 0) Color.WHITE else accent)
    }

    private fun applyGridState() {
        gridView.showGrid = gridState >= 1
        gridView.showLevel = gridState == 2
        registerLevelSensor()
    }

    // =====================================================================
    //  Вспышка, таймер, затвор
    // =====================================================================

    private fun cycleFlash() {
        flash = if (isVideo()) {
            if (flash == 3) 0 else 3
        } else {
            (flash + 1) % 4
        }
        applyFlash()
        updateTopBar()
        val names = listOf("выкл", "авто", "вкл", "фонарик")
        Toast.makeText(this, "Вспышка: " + names[flash], Toast.LENGTH_SHORT).show()
    }

    /** Тёмная сцена: ISO * выдержка (сек) выше порога. */
    private fun sceneNeedsFlash(): Boolean = lastIso * (lastExp / 1e9) >= 10.0

    private fun endTempTorch(temp: Boolean) {
        if (temp && flash != 3) camera?.cameraControl?.enableTorch(false)
    }

    private fun applyFlash() {
        // Вспышку включаем сами (фонарик перед кадром): так работает на всех Xiaomi
        imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
        camera?.cameraControl?.enableTorch(flash == 3)
    }

    private fun onShutter() {
        if (counting) {
            counting = false
            mainHandler.removeCallbacksAndMessages(null)
            countdownText.visibility = View.GONE
            return
        }
        if (isVideo() && recording != null) {
            stopRecording()
            return
        }
        if (timerSec > 0) {
            startCountdown(timerSec) { doCapture() }
        } else {
            doCapture()
        }
    }

    private fun startCountdown(sec: Int, done: () -> Unit) {
        counting = true
        var left = sec
        countdownText.visibility = View.VISIBLE
        val tick = object : Runnable {
            override fun run() {
                if (!counting) return
                if (left <= 0) {
                    counting = false
                    countdownText.visibility = View.GONE
                    done()
                } else {
                    countdownText.text = left.toString()
                    left--
                    mainHandler.postDelayed(this, 1000)
                }
            }
        }
        tick.run()
    }

    private fun doCapture() {
        if (isVideo()) startRecording() else takePhoto()
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun takePhoto() {
        if (imageCapture == null) return
        val fire = flash == 2 || (flash == 1 && sceneNeedsFlash())
        if (fire && camera?.cameraInfo?.hasFlashUnit() == true) {
            // даём экспозиции подстроиться под свет вспышки
            camera?.cameraControl?.enableTorch(true)
            mainHandler.postDelayed({ captureNow(true) }, 500)
        } else {
            captureNow(false)
        }
    }

    private fun captureNow(tempTorch: Boolean) {
        val ic = imageCapture ?: return
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_${stamp()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
        }
        val meta = ImageCapture.Metadata().apply {
            isReversedHorizontal =
                lensFacing == CameraSelector.LENS_FACING_FRONT && prefs.getBoolean("mirror", true)
        }
        val opts = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
        ).setMetadata(meta).build()

        flashOverlay.alpha = 0.7f
        flashOverlay.animate().alpha(0f).setDuration(180).start()

        ic.takePicture(opts, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    endTempTorch(tempTorch)
                    r.savedUri?.let { setLastUri(it) }
                }

                override fun onError(e: ImageCaptureException) {
                    endTempTorch(tempTorch)
                    Toast.makeText(this@MainActivity, "Ошибка съёмки: ${e.message}", Toast.LENGTH_LONG).show()
                }
            })
    }

    @SuppressLint("MissingPermission")
    private fun startRecording() {
        val vc = videoCapture ?: return
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_${stamp()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
        }
        val out = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(cv).build()
        var pending = vc.output.prepareRecording(this, out)
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()

        recording = pending.start(ContextCompat.getMainExecutor(this)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> {
                    recStartTime = SystemClock.elapsedRealtime()
                    recText.visibility = View.VISIBLE
                    modeRow.visibility = View.INVISIBLE
                    updateShutterUi()
                    tickRecTimer()
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recText.visibility = View.GONE
                    modeRow.visibility = View.VISIBLE
                    updateShutterUi()
                    if (!ev.hasError()) {
                        setLastUri(ev.outputResults.outputUri)
                    } else {
                        Toast.makeText(this, "Ошибка записи видео", Toast.LENGTH_LONG).show()
                    }
                }
                else -> {}
            }
        }
    }

    private fun tickRecTimer() {
        if (recording == null) return
        val s = (SystemClock.elapsedRealtime() - recStartTime) / 1000
        recText.text = String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
        mainHandler.postDelayed({ tickRecTimer() }, 500)
    }

    private fun stopRecording() {
        recording?.stop()
    }

    private fun setLastUri(uri: Uri) {
        lastUri = uri
        prefs.edit().putString("lastUri", uri.toString()).apply()
        updateThumb(uri)
    }

    private fun updateThumb(uri: Uri) {
        Thread {
            try {
                val bmp = contentResolver.loadThumbnail(uri, Size(256, 256), null)
                runOnUiThread {
                    thumbBtn.setPadding(0, 0, 0, 0)
                    thumbBtn.setImageBitmap(bmp)
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun openGallery() {
        startActivity(Intent(this, GalleryActivity::class.java))
    }

    /** Плитка последнего снимка: берём самый свежий файл (после удаления обновляется). */
    private fun refreshThumb() {
        Thread {
            val first = MediaRepo.query(this).firstOrNull()
            runOnUiThread {
                if (first != null) {
                    lastUri = first.uri
                    updateThumb(first.uri)
                } else {
                    lastUri = null
                    val pad = (14 * resources.displayMetrics.density).toInt()
                    thumbBtn.setImageResource(R.drawable.ic_photo_placeholder)
                    thumbBtn.setPadding(pad, pad, pad, pad)
                }
            }
        }.start()
    }

    // =====================================================================
    //  Камера
    // =====================================================================

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val provider = f.get()
            cameraProvider = provider
            val ef = ExtensionsManager.getInstanceAsync(this, provider)
            ef.addListener({
                extensions = try { ef.get() } catch (_: Exception) { null }
                scanBackCameras()
                if (backCamId != null && backCams.none { it.id == backCamId }) backCamId = null
                modesFinal = true
                rebuildModes()
                bindUseCases()
            }, ContextCompat.getMainExecutor(this))
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindUseCases() {
        val provider = cameraProvider ?: return
        provider.unbindAll()
        camera = null
        imageCapture = null
        videoCapture = null
        zoomLive?.removeObserver(zoomObserver)

        val baseSel = baseSelector()
        val extMode = when (mode) {
            Mode.PORTRAIT -> ExtensionMode.BOKEH
            Mode.NIGHT -> ExtensionMode.NIGHT
            else -> ExtensionMode.NONE
        }
        val useExt = extMode != ExtensionMode.NONE && extensions != null
        val selector = if (useExt)
            extensions!!.getExtensionEnabledCameraSelector(baseSel, extMode) else baseSel

        // доступные качества видео
        try {
            val info = baseSel.filter(provider.availableCameraInfos).firstOrNull()
            if (info != null) {
                val supported = QualitySelector.getSupportedQualities(info)
                val order = listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD)
                videoQualities = order.filter { it in supported }
                // выбранное качество, а если его нет у этой камеры — FHD
                videoQualityIdx = videoQualities.indexOf(wantedQuality).takeIf { it >= 0 }
                    ?: videoQualities.indexOf(Quality.FHD).coerceAtLeast(0)
            }
        } catch (_: Exception) {
        }

        val strategy = if (effective169())
            AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
        else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val rs = ResolutionSelector.Builder().setAspectRatioStrategy(strategy).build()

        val previewBuilder = Preview.Builder().setResolutionSelector(rs)
        if (!useExt) {
            Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(captureCb)
        }
        val preview = previewBuilder.build().also { it.setSurfaceProvider(previewView.surfaceProvider) }

        val cases = mutableListOf<UseCase>(preview)

        if (isVideo()) {
            val q = videoQualities.getOrNull(videoQualityIdx) ?: Quality.FHD
            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(q))
                ).build()
            val vc = VideoCapture.withOutput(recorder)
            videoCapture = vc
            cases.add(vc)
        } else {
            val ic = ImageCapture.Builder()
                .setCaptureMode(
                    if (prefs.getBoolean("maxQuality", true))
                        ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                    else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                )
                .setResolutionSelector(rs)
                .build()
            imageCapture = ic
            cases.add(ic)

            val wantHist = mode == Mode.PRO || (mode == Mode.PHOTO && prefs.getBoolean("hist", false))
            if (wantHist && !useExt) {
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { img ->
                    try {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastHistTime > 150) {
                            lastHistTime = now
                            val plane = img.planes[0]
                            val buf = plane.buffer
                            val rowStride = plane.rowStride
                            val pixStride = plane.pixelStride
                            val bins = IntArray(64)
                            var y = 0
                            while (y < img.height) {
                                var x = 0
                                while (x < img.width) {
                                    val v = buf.get(y * rowStride + x * pixStride).toInt() and 0xFF
                                    bins[v shr 2]++
                                    x += 4
                                }
                                y += 4
                            }
                            runOnUiThread { histogram.setData(bins) }
                        }
                    } catch (_: Exception) {
                    } finally {
                        img.close()
                    }
                }
                cases.add(analysis)
            }
        }

        try {
            val cam = provider.bindToLifecycle(this, selector, *cases.toTypedArray())
            camera = cam
            zoomLive = cam.cameraInfo.zoomState
            zoomLive?.observe(this, zoomObserver)
            readCharacteristics(cam)
            buildZoomChips(cam)
            applyFlash()
            pendingZoom?.let { pz ->
                val zs = cam.cameraInfo.zoomState.value
                cam.cameraControl.setZoomRatio(pz.coerceIn(zs?.minZoomRatio ?: pz, zs?.maxZoomRatio ?: pz))
                pendingZoom = null
            }
            if (mode == Mode.PRO) {
                applyPro()
                if (selectedParam == Param.FOCUS && minFocusDist <= 0f) selectedParam = Param.ISO
                selectParam(selectedParam)
                updateChips()
                // повторно применяем ручные настройки, когда камера уже открылась
                mainHandler.postDelayed({ if (mode == Mode.PRO) applyPro() }, 500)
            }
        } catch (e: Exception) {
            if (backCamId != null) {
                backCamId = null
                rebuildModes()
                bindUseCases()
                return
            }
            Toast.makeText(this, "Не удалось запустить камеру: ${e.message}", Toast.LENGTH_LONG).show()
        }
        updateModeUi()
    }

    private fun readCharacteristics(cam: Camera) {
        try {
            val ci = Camera2CameraInfo.from(cam.cameraInfo)
            isoRange = ci.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            boostRange = ci.getCameraCharacteristic(CameraCharacteristics.CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE)
            expRange = ci.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            minFocusDist = ci.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        } catch (_: Exception) {
            isoRange = null
            boostRange = null
            expRange = null
            minFocusDist = 0f
        }
        isoVal = isoVal.toDouble().coerceIn(isoLo(), isoHi()).roundToInt()
        expVal = expVal.toDouble().coerceIn(expLo(), expHi()).toLong()
        val es = cam.cameraInfo.exposureState
        evRange = es.exposureCompensationRange
        evStep = es.exposureCompensationStep.toFloat()
        evIdx = evIdx.coerceIn(evRange.lower, evRange.upper)
    }

    // ---- Зум ----

    private fun baseSelector(): CameraSelector {
        val b = CameraSelector.Builder().requireLensFacing(lensFacing)
        val id = backCamId
        if (lensFacing == CameraSelector.LENS_FACING_BACK && id != null) {
            b.addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == id } }
        }
        return b.build()
    }

    /** Находит все задние камеры и считает их эквивалентное фокусное расстояние. */
    private fun scanBackCameras() {
        val provider = cameraProvider ?: return
        try {
            val infos = provider.availableCameraInfos
            val main = CameraSelector.DEFAULT_BACK_CAMERA.filter(infos).firstOrNull()
            mainBackId = main?.let { Camera2CameraInfo.from(it).cameraId }
            main?.zoomState?.value?.let {
                mainMinZoom = it.minZoomRatio
                mainMaxZoom = it.maxZoomRatio
            }
            val list = mutableListOf<BackCam>()
            val backSel = CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()
            for (info in backSel.filter(infos)) {
                val c2 = Camera2CameraInfo.from(info)
                val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.firstOrNull() ?: continue
                val size = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: continue
                val diag = hypot(size.width, size.height)
                if (diag <= 0f) continue
                val minFd = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                val px = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                val mp = if (px != null) px.width * px.height / 1e6f else 99f
                list.add(BackCam(c2.cameraId, focal * 43.27f / diag, minFd >= 15f && mp <= 3.5f))
            }
            backCams = list
        } catch (_: Exception) {
            backCams = emptyList()
        }
    }

    private fun fmtRatio(r: Float): String {
        if (r < 1f) return "." + (r * 10).roundToInt()
        val n = r.roundToInt()
        return if (abs(r - n) < 0.15f) "${n}x" else String.format(Locale.US, "%.1fx", r)
    }

    private fun currentCamKey(): String? =
        if (lensFacing == CameraSelector.LENS_FACING_BACK) backCamId else null

    private fun buildZoomChips(cam: Camera) {
        zoomRow.removeAllViews()
        val z = cam.cameraInfo.zoomState.value ?: return
        val dp = resources.displayMetrics.density
        val onBack = lensFacing == CameraSelector.LENS_FACING_BACK
        val mainEq = backCams.firstOrNull { it.id == mainBackId }?.eq

        // дополнительные физические камеры (которых нет в зуме основной)
        val extras = mutableListOf<Pair<BackCam, Float>>()
        if (onBack && mainEq != null) {
            for (c in backCams) {
                if (c.id == mainBackId) continue
                val r = c.eq / mainEq
                val covered = r < 0.95f && mainMinZoom < 0.95f
                if (!c.macro && (covered || (r in 0.95f..1.4f))) continue
                extras.add(c to r)
            }
        }

        val chips = mutableListOf<ZChip>()
        val minZ = if (onBack) mainMinZoom else z.minZoomRatio
        val maxZ = if (onBack) mainMaxZoom else z.maxZoomRatio
        listOf(0.6f, 1f, 2f, 5f, 10f).filter { lv ->
            lv >= minZ - 0.01f && lv <= maxZ + 0.01f &&
                extras.none { (c, r) -> !c.macro && r >= 1.4f && abs(lv / r - 1f) < 0.15f }
        }.forEach { lv ->
            chips.add(ZChip(if (lv < 1f) ".6" else "${lv.toInt()}x", null, lv, lv))
        }
        extras.forEach { (c, r) ->
            chips.add(
                if (c.macro) ZChip("М", c.id, 1f, -1f)
                else ZChip(fmtRatio(r), c.id, 1f, r)
            )
        }
        chips.sortBy { it.sort }

        chips.forEach { chip ->
            val tv = TextView(this).apply {
                text = chip.label
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = android.view.Gravity.CENTER
                setBackgroundResource(R.drawable.bg_chip)
                tag = chip
                setOnClickListener { onZoomChip(chip) }
            }
            val size = (38 * dp).toInt()
            val lp = LinearLayout.LayoutParams(size, size)
            lp.marginStart = (6 * dp).toInt()
            lp.marginEnd = (6 * dp).toInt()
            zoomRow.addView(tv, lp)
        }
        onZoomChanged(z.zoomRatio)
    }

    private fun onZoomChip(chip: ZChip) {
        if (lensFacing == CameraSelector.LENS_FACING_FRONT || chip.camId == currentCamKey()) {
            val zs = camera?.cameraInfo?.zoomState?.value ?: return
            camera?.cameraControl?.setZoomRatio(chip.zoom.coerceIn(zs.minZoomRatio, zs.maxZoomRatio))
        } else {
            if (recording != null) return
            backCamId = chip.camId
            pendingZoom = chip.zoom
            rebuildModes()
            bindUseCases()
        }
    }

    private fun onZoomChanged(ratio: Float) {
        val key = currentCamKey()
        var near = false
        for (i in 0 until zoomRow.childCount) {
            val tv = zoomRow.getChildAt(i) as TextView
            val chip = tv.tag as ZChip
            val active = chip.camId == key &&
                (chip.camId != null || abs(chip.zoom - ratio) < 0.05f)
            tv.setTextColor(if (active) accent else Color.WHITE)
            if (active) near = true
        }
        if (near) {
            zoomLabel.visibility = View.GONE
        } else {
            zoomLabel.visibility = View.VISIBLE
            zoomLabel.text = String.format(Locale.US, "%.1fx", ratio)
        }
    }

    // ---- Фокус по тапу ----

    private fun tapToFocus(x: Float, y: Float) {
        val cam = camera ?: return
        if (mode == Mode.PRO && !focusAuto) return
        try {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(
                point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
            ).setAutoCancelDuration(4, java.util.concurrent.TimeUnit.SECONDS).build()
            cam.cameraControl.startFocusAndMetering(action)
        } catch (_: Exception) {
        }
        val half = focusRing.width / 2f
        focusRing.animate().cancel()
        focusRing.x = x - half
        focusRing.y = y - half
        focusRing.alpha = 1f
        focusRing.scaleX = 1.4f
        focusRing.scaleY = 1.4f
        focusRing.animate().scaleX(1f).scaleY(1f).setDuration(200).withEndAction {
            focusRing.animate().alpha(0f).setStartDelay(900).setDuration(300).start()
        }.start()
    }

    // =====================================================================
    //  PRO
    // =====================================================================

    private fun isoLo() = (isoRange?.lower ?: 50).toDouble()
    private fun isoHi() = maxOf(isoRange?.upper ?: 3200, 6400).toDouble()
    private fun expLo() = (expRange?.lower ?: 125_000L).coerceAtLeast(125_000L).toDouble()
    private fun expHi() = (expRange?.upper ?: 1_000_000_000L)
        .coerceAtMost(if (isVideo()) 33_333_333L else 4_000_000_000L).toDouble()

    private fun logMap(p: Int, lo: Double, hi: Double) = lo * (hi / lo).pow(p / 1000.0)
    private fun logInv(v: Double, lo: Double, hi: Double) =
        (ln(v.coerceIn(lo, hi) / lo) / ln(hi / lo) * 1000).roundToInt().coerceIn(0, 1000)

    private fun evFactor() = 2.0.pow((evIdx * evStep).toDouble())
    private fun curIso() = if (isoAuto && shutterAuto) lastIso else isoVal
    private fun curExp() = if (isoAuto && shutterAuto) lastExp else expVal

    private fun fmtShutter(ns: Long): String =
        if (ns >= 500_000_000L) String.format(Locale.US, "%.1fs", ns / 1e9)
        else "1/${(1e9 / ns).roundToInt()}"

    private fun selectParam(p: Param) {
        if (p == Param.FOCUS && minFocusDist <= 0f) {
            Toast.makeText(this, "Ручной фокус не поддерживается этой камерой", Toast.LENGTH_SHORT).show()
            return
        }
        selectedParam = p
        updatingSlider = true
        when (p) {
            Param.EV -> {
                proSlider.max = (evRange.upper - evRange.lower).coerceAtLeast(1)
                proSlider.progress = evIdx - evRange.lower
                autoBtn.text = "0"
            }
            Param.ISO -> {
                proSlider.max = 1000
                proSlider.progress = logInv(curIso().toDouble(), isoLo(), isoHi())
                autoBtn.text = "AUTO"
            }
            Param.SHUTTER -> {
                proSlider.max = 1000
                proSlider.progress = logInv(curExp().toDouble(), expLo(), expHi())
                autoBtn.text = "AUTO"
            }
            Param.WB -> {
                proSlider.max = wbList.size - 1
                proSlider.progress = wbIdx
                autoBtn.text = "AUTO"
            }
            Param.FOCUS -> {
                proSlider.max = 100
                proSlider.progress = focusPos
                autoBtn.text = "AF"
            }
        }
        updatingSlider = false
        updateChips()
    }

    private fun onSliderChanged(progress: Int) {
        when (selectedParam) {
            Param.EV -> {
                evIdx = evRange.lower + progress
                applyPro()
            }
            Param.ISO -> {
                // при переходе из полного авто «замораживаем» выдержку (без учёта EV)
                if (isoAuto && shutterAuto) expVal = (lastExp / evFactor()).toLong()
                isoAuto = false
                isoVal = logMap(progress, isoLo(), isoHi()).roundToInt()
                applyPro()
            }
            Param.SHUTTER -> {
                if (isoAuto && shutterAuto) isoVal = (lastIso / evFactor()).roundToInt()
                shutterAuto = false
                expVal = logMap(progress, expLo(), expHi()).toLong()
                applyPro()
            }
            Param.WB -> {
                wbIdx = progress
                applyPro()
            }
            Param.FOCUS -> {
                focusAuto = false
                focusPos = progress
                applyPro()
            }
        }
        updateChips()
    }

    private fun resetSelectedParam() {
        when (selectedParam) {
            Param.EV -> evIdx = 0
            Param.ISO -> isoAuto = true
            Param.SHUTTER -> shutterAuto = true
            Param.WB -> wbIdx = 0
            Param.FOCUS -> focusAuto = true
        }
        applyPro()
        selectParam(selectedParam)
    }

    private fun applyPro() {
        val cam = camera ?: return
        val c2 = try {
            Camera2CameraControl.from(cam.cameraControl)
        } catch (_: Exception) {
            return
        }
        if (mode != Mode.PRO) {
            c2.clearCaptureRequestOptions()
            return
        }
        val b = CaptureRequestOptions.Builder()
        val aeManual = !isoAuto || !shutterAuto
        if (aeManual) {
            val hwMin = isoRange?.lower ?: 50
            val hwMax = isoRange?.upper ?: 3200
            val minExp = expLo()
            val maxExp = expHi()

            // EV вручную: масштабируем выдержку, остаток уходит в ISO
            val wantedExp = expVal * evFactor()
            val exp0 = wantedExp.coerceIn(minExp, maxExp)
            var iso = (isoVal * (wantedExp / exp0)).coerceAtLeast(hwMin.toDouble())
            var exp = exp0

            // ISO выше аппаратного максимума: post-RAW boost, остаток — выдержкой
            var sensorIso = iso
            var boost = 100
            if (iso > hwMax) {
                sensorIso = hwMax.toDouble()
                val factor = iso / hwMax
                val boostMax = boostRange?.upper ?: 100
                val bp = (factor * 100).coerceIn(100.0, boostMax.toDouble().coerceAtLeast(100.0))
                boost = bp.toInt()
                val rest = factor * 100 / bp
                if (rest > 1.01) exp = (exp * rest).coerceAtMost(maxExp)
            }

            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.setCaptureRequestOption(
                CaptureRequest.SENSOR_SENSITIVITY,
                sensorIso.roundToInt().coerceIn(hwMin, hwMax)
            )
            b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exp.toLong())
            if (boost > 100) {
                b.setCaptureRequestOption(CaptureRequest.CONTROL_POST_RAW_SENSITIVITY_BOOST, boost)
            }
        } else {
            // автоэкспозиция: обычная компенсация
            cam.cameraControl.setExposureCompensationIndex(evIdx)
        }
        if (wbIdx > 0) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wbList[wbIdx].mode)
        }
        if (!focusAuto && minFocusDist > 0f) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, minFocusDist * focusPos / 100f)
        }
        c2.setCaptureRequestOptions(b.build())
    }

    private fun updateChips() {
        val evText = if (evIdx == 0) "0" else String.format(Locale.US, "%+.1f", evIdx * evStep)
        val texts = mapOf(
            Param.EV to "EV\n$evText",
            Param.ISO to "ISO\n" + if (isoAuto) "AUTO" else isoVal.toString(),
            Param.SHUTTER to "S\n" + if (shutterAuto) "AUTO" else fmtShutter(expVal),
            Param.WB to "WB\n" + wbList[wbIdx].label,
            Param.FOCUS to "F\n" + if (focusAuto) "AF" else "MF"
        )
        chips.forEach { (p, tv) ->
            tv.text = texts[p]
            tv.setTextColor(if (p == selectedParam) accent else Color.WHITE)
            tv.alpha = if (p == Param.FOCUS && minFocusDist <= 0f) 0.3f else 1f
        }
    }

    // =====================================================================
    //  Уровень (акселерометр)
    // =====================================================================

    private var smoothAngle = 0f

    private val levelListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val x = e.values[0]
            val y = e.values[1]
            val a = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
            smoothAngle += (a - smoothAngle) * 0.2f
            gridView.angle = smoothAngle
        }

        override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
    }

    private fun registerLevelSensor() {
        val sm = sensorManager ?: return
        sm.unregisterListener(levelListener)
        if (gridState == 2) {
            val s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sm.registerListener(levelListener, s, SensorManager.SENSOR_DELAY_UI)
        }
    }

    // =====================================================================
    //  Настройки
    // =====================================================================

    private fun showSettings() {
        val labels = arrayOf(
            "Кнопки громкости = затвор",
            "Максимальное качество фото",
            "Гистограмма в режиме ФОТО",
            "Зеркалить селфи"
        )
        val keys = arrayOf("volShutter", "maxQuality", "hist", "mirror")
        val defaults = booleanArrayOf(true, true, false, true)
        val checked = BooleanArray(keys.size) { prefs.getBoolean(keys[it], defaults[it]) }
        AlertDialog.Builder(this)
            .setTitle("Настройки камеры")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("ОК") { _, _ ->
                val ed = prefs.edit()
                keys.forEachIndexed { i, k -> ed.putBoolean(k, checked[i]) }
                ed.apply()
                bindUseCases()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
