package com.unioncnc.laserguide

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.jiangdg.ausbc.MultiCameraClient
import com.jiangdg.ausbc.callback.ICameraStateCallBack
import com.jiangdg.ausbc.callback.IPreviewDataCallBack
import com.jiangdg.ausbc.camera.CameraUVC
import com.jiangdg.ausbc.camera.bean.CameraRequest
import com.jiangdg.ausbc.widget.AspectRatioTextureView
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    companion object {
        // SHA-256 of "123321789987"
        private const val SETTINGS_PWD_HASH =
            "3b1548e81048d36f1747120e3758a088a1c69c5b2f8d2d9c204687407f9a3706"
    }

    private lateinit var settings: LaserSettings
    private val processor = LaserProcessor()
    private val isProcessing = AtomicBoolean(false)

    private lateinit var ivCamera: ImageView
    private lateinit var ivMask: ImageView
    private lateinit var tvLiveInfo: TextView
    private lateinit var btnSettings: Button
    private lateinit var settingsScroll: ScrollView
    private lateinit var spnOtgCamera: Spinner
    private lateinit var uvcSurfaceContainer: FrameLayout

    private var settingsUnlocked = false
    private var settingsVisible = false

    private var multiCameraClient: MultiCameraClient? = null
    private var currentCamera: MultiCameraClient.ICamera? = null
    private val usbDevices = mutableListOf<UsbDevice>()
    private var toneGenerator: ToneGenerator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen always on while app is running
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        OpenCVLoader.initLocal()
        settings = SettingsManager.load(this)
        toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 90)

        setContentView(R.layout.activity_main)
        bindViews()
        setupSliders()
        retranslate()
        initOtgCameraManager()
    }

    private fun bindViews() {
        ivCamera = findViewById(R.id.ivCamera)
        ivMask = findViewById(R.id.ivMask)
        tvLiveInfo = findViewById(R.id.tvLiveInfo)
        btnSettings = findViewById(R.id.btnSettings)
        settingsScroll = findViewById(R.id.settingsScroll)
        spnOtgCamera = findViewById(R.id.spnOtgCamera)
        uvcSurfaceContainer = findViewById(R.id.uvcSurfaceContainer)

        val chkZoom = findViewById<CheckBox>(R.id.chkZoom2x)
        chkZoom.isChecked = settings.enlargeCircle
        chkZoom.setOnCheckedChangeListener { _, isChecked ->
            settings.enlargeCircle = isChecked
        }

        val chkWhite = findViewById<CheckBox>(R.id.chkWhiteCore)
        chkWhite.isChecked = settings.useWhiteCore
        chkWhite.setOnCheckedChangeListener { _, isChecked ->
            settings.useWhiteCore = isChecked
        }

        val chkRound = findViewById<CheckBox>(R.id.chkRoundness)
        chkRound.isChecked = settings.filterShape
        chkRound.setOnCheckedChangeListener { _, isChecked ->
            settings.filterShape = isChecked
        }

        val rbAr = findViewById<RadioButton>(R.id.rbAr)
        val rbEn = findViewById<RadioButton>(R.id.rbEn)
        if (settings.lang == "ar") rbAr.isChecked = true else rbEn.isChecked = true
        findViewById<RadioGroup>(R.id.rgLang).setOnCheckedChangeListener { _, checkedId ->
            settings.lang = if (checkedId == R.id.rbAr) "ar" else "en"
            retranslate()
        }

        btnSettings.setOnClickListener { toggleSettings() }
        findViewById<Button>(R.id.btnSaveSettings).setOnClickListener {
            val ok = SettingsManager.save(this, settings)
            val btn = it as Button
            btn.text = if (ok) (if (settings.lang == "ar") "✓ تم الحفظ" else "✓ Saved")
                       else (if (settings.lang == "ar") "✗ فشل الحفظ" else "✗ Save failed")
            btn.postDelayed({ retranslate() }, 1400)
        }

        findViewById<Button>(R.id.btnResetCenter).setOnClickListener {
            settings.centerX = LaserProcessor.W / 2
            settings.centerY = LaserProcessor.H / 2
            setupSliders()
        }

        findViewById<Button>(R.id.btnRefreshOtg).setOnClickListener {
            refreshOtgDeviceList()
        }
    }

    private fun toggleSettings() {
        if (settingsVisible) {
            settingsScroll.visibility = View.GONE
            settingsVisible = false
            retranslate()
            return
        }
        if (!settingsUnlocked) {
            askPassword {
                settingsUnlocked = true
                settingsScroll.visibility = View.VISIBLE
                settingsVisible = true
                retranslate()
            }
            return
        }
        settingsScroll.visibility = View.VISIBLE
        settingsVisible = true
        retranslate()
    }

    private fun askPassword(onSuccess: () -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = if (settings.lang == "ar") "الباسورد" else "Password"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        AlertDialog.Builder(this)
            .setTitle(if (settings.lang == "ar") "🔒 الإعدادات مقفولة" else "🔒 Settings Locked")
            .setMessage(if (settings.lang == "ar") "أدخل الباسورد لفتح الإعدادات:" else "Enter password to open settings:")
            .setView(input)
            .setPositiveButton(if (settings.lang == "ar") "فتح" else "Open") { _, _ ->
                val entered = input.text.toString()
                val hash = MessageDigest.getInstance("SHA-256")
                    .digest(entered.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                if (hash == SETTINGS_PWD_HASH) {
                    onSuccess()
                } else {
                    Toast.makeText(
                        this,
                        if (settings.lang == "ar") "✗ باسورد غلط" else "✗ Wrong password",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(if (settings.lang == "ar") "إلغاء" else "Cancel", null)
            .show()
    }

    private fun setupSliders() {
        val container = findViewById<LinearLayout>(R.id.slidersContainer)
        container.removeAllViews()
        val ar = settings.lang == "ar"

        addIntSlider(container, if (ar) "التشبع" else "Saturation", 0, 255, settings.sMin) { settings.sMin = it }
        addIntSlider(container, if (ar) "سطوع الأبيض" else "White V", 100, 255, settings.whiteMin) { settings.whiteMin = it }
        addIntSlider(container, if (ar) "تشبع الأبيض" else "White S max", 0, 180, settings.whiteSMax) { settings.whiteSMax = it }
        addIntSlider(container, if (ar) "بداية الهالة" else "Halo inner", 2, 40, settings.haloRMin) { settings.haloRMin = it }
        addIntSlider(container, if (ar) "نهاية الهالة" else "Halo outer", 10, 80, settings.haloRMax) { settings.haloRMax = it }
        addIntSlider(container, if (ar) "نسبة الهالة %" else "Halo %", 40, 100, settings.haloCoverage) { settings.haloCoverage = it }
        addIntSlider(container, if (ar) "أقل مساحة" else "Min Area", 1, 200, settings.minArea) { settings.minArea = it }
        addIntSlider(container, if (ar) "الاستدارة %" else "Roundness %", 0, 100, (settings.aspectMin * 100).toInt()) { settings.aspectMin = it / 100f }
        addIntSlider(container, if (ar) "المركز X" else "Center X", 0, LaserProcessor.W, settings.centerX) { settings.centerX = it }
        addIntSlider(container, if (ar) "المركز Y" else "Center Y", 0, LaserProcessor.H, settings.centerY) { settings.centerY = it }
        addIntSlider(container, if (ar) "نصف قطر ROI" else "ROI Radius", 30, 400, settings.roiRadius) { settings.roiRadius = it }
        addIntSlider(container, if (ar) "التسامح" else "Deadband", 0, 100, settings.centerTol) { settings.centerTol = it }
    }

    private fun addIntSlider(
        parent: LinearLayout, label: String, min: Int, max: Int, init: Int, onChanged: (Int) -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4, 0, 4)
        }
        val tvLabel = TextView(this).apply {
            text = label
            setTextColor(ContextCompat.getColor(context, R.color.text_dim))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(150, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val tvVal = TextView(this).apply {
            text = init.toString()
            setTextColor(ContextCompat.getColor(context, R.color.accent))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(60, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val seek = SeekBar(this).apply {
            this.max = max - min
            progress = (init - min).coerceIn(0, max - min)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    tvVal.text = v.toString()
                    onChanged(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        row.addView(tvLabel)
        row.addView(seek)
        row.addView(tvVal)
        parent.addView(row)
    }

    private fun retranslate() {
        val ar = settings.lang == "ar"
        findViewById<TextView>(R.id.tvHeader).text = if (ar) "🎯  دليل الليزر" else "🎯  LASER GUIDE"
        btnSettings.text = if (settingsVisible) (if (ar) "✕ إغلاق" else "✕ Close")
                           else (if (ar) "⚙ الإعدادات" else "⚙ Settings")
        findViewById<CheckBox>(R.id.chkZoom2x).text = if (ar) "⭕  تكبير الصورة (Zoom 2x)" else "⭕  Digital Zoom (2x)"
        findViewById<Button>(R.id.btnSaveSettings).text = if (ar) "💾  حفظ الإعدادات" else "💾  Save Settings"
        findViewById<CheckBox>(R.id.chkWhiteCore).text = if (ar) "✓ تفعيل الأبيض (دقة عالية)" else "✓ Enable white (high accuracy)"
        findViewById<TextView>(R.id.lblLang).text = if (ar) "🌐  اللغة" else "🌐  Language"
        findViewById<TextView>(R.id.lblCamera).text = if (ar) "📷  كاميرا OTG" else "📷  OTG Camera"
        findViewById<TextView>(R.id.lblMaskPreview).text = if (ar) "🔍  معاينة الليزر" else "🔍  Laser Preview"
        findViewById<CheckBox>(R.id.chkRoundness).text = if (ar) "تفعيل فلتر الاستدارة" else "Enable roundness filter"
        findViewById<Button>(R.id.btnResetCenter).text = if (ar) "⟲  إعادة ضبط المركز" else "⟲  Reset Center"
        findViewById<TextView>(R.id.lblLive).text = if (ar) "📊  البيانات المباشرة" else "📊  LIVE DATA"
        setupSliders()
    }

    // ==================== USB OTG CAMERA ====================
    private fun initOtgCameraManager() {
        multiCameraClient = MultiCameraClient(this, object : com.jiangdg.ausbc.callback.IDeviceConnectCallBack {
            override fun onAttachDev(device: UsbDevice?) {
                runOnUiThread {
                    refreshOtgDeviceList()
                    device?.let { multiCameraClient?.requestPermission(it) }
                }
            }

            override fun onDetachDec(device: UsbDevice?) {
                runOnUiThread {
                    currentCamera?.closeCamera()
                    currentCamera = null
                    refreshOtgDeviceList()
                    tvLiveInfo.text = if (settings.lang == "ar") "تم فصل كاميرا OTG" else "OTG Camera Disconnected"
                }
            }

            override fun onConnectDev(device: UsbDevice?, ctrlBlock: com.jiangdg.usb.USBMonitor.UsbControlBlock?) {
                if (device == null || ctrlBlock == null) return
                runOnUiThread {
                    openUvcCamera(device, ctrlBlock)
                }
            }

            override fun onDisConnectDec(device: UsbDevice?, ctrlBlock: com.jiangdg.usb.USBMonitor.UsbControlBlock?) {
                runOnUiThread {
                    currentCamera?.closeCamera()
                    currentCamera = null
                }
            }

            override fun onCancelDev(device: UsbDevice?) {}
        })
        multiCameraClient?.register()
        refreshOtgDeviceList()
    }

    private fun refreshOtgDeviceList() {
        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        usbDevices.clear()
        val names = mutableListOf<String>()

        usbManager.deviceList.values.forEach { dev ->
            usbDevices.add(dev)
            val title = dev.productName ?: "USB Camera (${dev.vendorId}:${dev.productId})"
            names.add("OTG: $title")
        }

        if (names.isEmpty()) {
            names.add(if (settings.lang == "ar") "لا توجد كاميرا OTG متصلة" else "No OTG Camera connected")
        }

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        spnOtgCamera.adapter = adapter
        spnOtgCamera.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos in usbDevices.indices) {
                    multiCameraClient?.requestPermission(usbDevices[pos])
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun openUvcCamera(device: UsbDevice, ctrlBlock: com.jiangdg.usb.USBMonitor.UsbControlBlock) {
        currentCamera?.closeCamera()
        val cam = CameraUVC(this, device)
        cam.setUsbControlBlock(ctrlBlock)
        currentCamera = cam

        uvcSurfaceContainer.removeAllViews()
        val textureView = AspectRatioTextureView(this)
        uvcSurfaceContainer.addView(textureView)

        val request = CameraRequest.Builder()
            .setPreviewWidth(LaserProcessor.W)
            .setPreviewHeight(LaserProcessor.H)
            .setRenderMode(CameraRequest.RenderMode.OPENGL)
            .setDefaultRotateType(com.jiangdg.ausbc.render.env.RotateType.ANGLE_0)
            .create()

        cam.setCameraStateCallBack(object : ICameraStateCallBack {
            override fun onCameraState(
                self: MultiCameraClient.ICamera,
                code: ICameraStateCallBack.State,
                msg: String?
            ) {
                if (code == ICameraStateCallBack.State.OPENED) {
                    cam.addPreviewDataCallBack(object : IPreviewDataCallBack {
                        override fun onPreviewData(
                            data: ByteArray?,
                            width: Int,
                            height: Int,
                            format: IPreviewDataCallBack.DataFormat
                        ) {
                            if (data == null || !isProcessing.compareAndSet(false, true)) return
                            try {
                                val rgba = convertNv21ToRgba(data, width, height)
                                val res = processor.process(rgba, settings)
                                rgba.release()
                                runOnUiThread {
                                    ivCamera.setImageBitmap(res.displayBitmap)
                                    ivMask.setImageBitmap(res.maskBitmap)
                                    tvLiveInfo.text = res.liveText
                                    if (res.justCentered) {
                                        toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                                    }
                                }
                            } finally {
                                isProcessing.set(false)
                            }
                        }
                    })
                }
            }
        })
        cam.openCamera(textureView, request)
    }

    private fun convertNv21ToRgba(nv21: ByteArray, width: Int, height: Int): Mat {
        val yuv = Mat(height + height / 2, width, CvType.CV_8UC1)
        yuv.put(0, 0, nv21)
        val rgba = Mat()
        Imgproc.cvtColor(yuv, rgba, Imgproc.COLOR_YUV2RGBA_NV21)
        yuv.release()
        return rgba
    }

    override fun onDestroy() {
        super.onDestroy()
        currentCamera?.closeCamera()
        multiCameraClient?.unRegister()
        toneGenerator?.release()
    }
}
