package com.localsd.app

import android.app.Activity
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private val engine by lazy { SdEngine() }
    private lateinit var downloader: ModelDownloader

    // Arayuz
    private lateinit var statusText: TextView
    private lateinit var downloadBar: ProgressBar
    private lateinit var downloadButton: Button
    private lateinit var promptEdit: EditText
    private lateinit var resSpinner: Spinner
    private lateinit var stepSpinner: Spinner
    private lateinit var threadSpinner: Spinner
    private lateinit var seedEdit: EditText
    private lateinit var generateButton: Button
    private lateinit var cancelButton: Button
    private lateinit var progressText: TextView
    private lateinit var imageView: ImageView
    private lateinit var saveButton: Button

    // Durum
    @Volatile private var downloading = false
    @Volatile private var cancelDownload = false
    @Volatile private var generating = false
    private var loadedThreads = -1
    private var lastBitmap: Bitmap? = null
    private var genStartMs = 0L
    @Volatile private var progressLine = ""

    private val resValues = intArrayOf(256, 384, 512)
    private val stepValues = intArrayOf(1, 2, 4)
    private val threadValues = intArrayOf(2, 3, 4, 5, 6, 7, 8)

    private val ticker = object : Runnable {
        override fun run() {
            if (!generating) return
            updateProgressText()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = getExternalFilesDir("models") ?: File(filesDir, "models")
        downloader = ModelDownloader(dir)
        buildUi()
        refreshModelState()
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelDownload = true
        if (generating) engine.nativeCancel()
    }

    // ---------------------------------------------------------------- Arayuz

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
        ).toInt()

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(Color.DKGRAY)
        setPadding(0, dp(12), 0, dp(2))
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun spinner(items: List<String>, selected: Int): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(
            this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items
        )
        setSelection(selected)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "Yerel Görsel Üretici"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Her şey telefonunda çalışır; üretim sırasında internet gerekmez."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.GRAY)
            setPadding(0, dp(2), 0, dp(8))
        })

        statusText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(statusText)

        downloadBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = View.GONE
        }
        root.addView(downloadBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        downloadButton = button("Modeli indir (≈2 GB)") { onDownloadClicked() }
        root.addView(downloadButton)

        root.addView(label("Ne çizilsin? (İngilizce yazarsan sonuç daha iyi olur)"))
        promptEdit = EditText(this).apply {
            hint = "ör. a cozy cabin in snowy mountains, golden hour, detailed"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        }
        root.addView(promptEdit)

        root.addView(label("Çözünürlük (küçük = hızlı)"))
        resSpinner = spinner(listOf("256 x 256 (hızlı)", "384 x 384", "512 x 512 (en iyi)"), 2)
        root.addView(resSpinner)

        root.addView(label("Adım sayısı (1 en hızlı; 2-4 biraz daha kaliteli)"))
        stepSpinner = spinner(listOf("1 adım", "2 adım", "4 adım"), 0)
        root.addView(stepSpinner)

        root.addView(label("İşlemci çekirdeği sayısı (hız için farklı değerler dene)"))
        threadSpinner = spinner(threadValues.map { "$it çekirdek" }, 2)
        root.addView(threadSpinner)

        root.addView(label("Tohum (boş bırakırsan rastgele)"))
        seedEdit = EditText(this).apply {
            hint = "ör. 12345"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        root.addView(seedEdit)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        generateButton = button("Üret") { onGenerateClicked() }
        cancelButton = button("İptal") { engine.nativeCancel() }.apply { visibility = View.GONE }
        row.addView(generateButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        row.addView(cancelButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)

        progressText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(progressText)

        imageView = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.parseColor("#EEEEEE"))
        }
        val side = resources.displayMetrics.widthPixels - dp(32)
        root.addView(imageView, LinearLayout.LayoutParams(side, side))

        saveButton = button("Galeriye kaydet") { saveToGallery() }.apply { visibility = View.GONE }
        root.addView(saveButton)

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
    }

    private fun refreshModelState() {
        val ready = downloader.isReady()
        val part = downloader.partialBytes()
        statusText.text = when {
            ready -> "Model hazır ✓ (${ModelConfig.FILE_NAME})"
            part > 0 -> "Model yarım kalmış: ${mb(part)} MB indirildi. Devam etmek için butona bas."
            else -> "Model henüz indirilmedi. İlk kullanımda bir kez indirilir (Wi-Fi önerilir)."
        }
        downloadButton.visibility = if (ready) View.GONE else View.VISIBLE
        downloadButton.text = if (downloading) "Duraklat" else
            if (part > 0) "İndirmeye devam et" else "Modeli indir (≈2 GB)"
        generateButton.isEnabled = ready && !generating
    }

    private fun mb(bytes: Long): Long = bytes / (1024 * 1024)

    // --------------------------------------------------------------- Indirme

    private fun onDownloadClicked() {
        if (downloading) {
            cancelDownload = true
            return
        }
        downloading = true
        cancelDownload = false
        downloadBar.visibility = View.VISIBLE
        downloadBar.progress = 0
        refreshModelState()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        Thread {
            val result = downloader.download(
                onProgress = { done, total ->
                    ui.post {
                        if (total > 0) {
                            downloadBar.progress = (done * 1000 / total).toInt()
                            statusText.text = "İndiriliyor: ${mb(done)} / ${mb(total)} MB " +
                                "(%${done * 100 / total})"
                        } else {
                            statusText.text = "İndiriliyor: ${mb(done)} MB"
                        }
                    }
                },
                isCancelled = { cancelDownload }
            )
            ui.post {
                downloading = false
                downloadBar.visibility = View.GONE
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                refreshModelState()
                when (result) {
                    is DownloadResult.Done -> toast("Model indirildi.")
                    is DownloadResult.Cancelled -> toast("İndirme duraklatıldı.")
                    is DownloadResult.Failed -> statusText.text = result.message
                }
            }
        }.start()
    }

    // ----------------------------------------------------------------- Uretim

    private fun onGenerateClicked() {
        if (generating) return
        val prompt = promptEdit.text.toString().trim()
        if (prompt.isEmpty()) {
            toast("Önce ne çizileceğini yaz.")
            return
        }
        if (!downloader.isReady()) {
            toast("Önce modeli indir.")
            return
        }

        val size = resValues[resSpinner.selectedItemPosition]
        val steps = stepValues[stepSpinner.selectedItemPosition]
        val threads = threadValues[threadSpinner.selectedItemPosition]
        val seed = seedEdit.text.toString().trim().toLongOrNull()
            ?: Random.nextLong(0, Int.MAX_VALUE.toLong())
        val modelPath = downloader.modelFile.absolutePath

        generating = true
        genStartMs = SystemClock.elapsedRealtime()
        progressLine = "Başlıyor…"
        generateButton.isEnabled = false
        cancelButton.visibility = View.VISIBLE
        saveButton.visibility = View.GONE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateProgressText()
        ui.postDelayed(ticker, 1000)

        Thread {
            var error: String? = null
            var generated: IntArray? = null

            try {
                if (loadedThreads != threads) {
                    error = engine.nativeCreate(modelPath, threads)
                    loadedThreads = if (error == null) threads else -1
                }
                if (error == null) {
                    generated = engine.nativeGenerate(prompt, size, size, steps, seed, listener)
                    if (generated == null) error = engine.nativeLastError()
                }
            } catch (t: Throwable) {
                error = "${t.javaClass.simpleName}: ${t.message}"
                generated = null
            }

            val pixels = generated
            val errorText = error
            val elapsed = (SystemClock.elapsedRealtime() - genStartMs) / 1000
            ui.post {
                generating = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                cancelButton.visibility = View.GONE
                generateButton.isEnabled = true

                if (pixels != null && pixels.size > 2) {
                    val w = pixels[0]
                    val h = pixels[1]
                    val bmp = Bitmap.createBitmap(pixels, 2, w, w, h, Bitmap.Config.ARGB_8888)
                    lastBitmap = bmp
                    imageView.setImageBitmap(bmp)
                    saveButton.visibility = View.VISIBLE
                    progressText.text = "Bitti: ${fmt(elapsed)} · ${w}x$h · $steps adım · " +
                        "tohum $seed · $threads çekirdek"
                } else {
                    progressText.text = "Hata: ${errorText ?: "bilinmeyen"}"
                    // Baglam bozulmus olabilir; bir sonraki denemede yeniden kur.
                    loadedThreads = -1
                }
            }
        }.start()
    }

    private val listener = object : ProgressListener {
        override fun onProgress(stage: String, done: Long, total: Long, stepSeconds: Float) {
            val line = when (stage) {
                "loading" -> "Model belleğe yükleniyor… (ilk üretimde uzun sürebilir)"
                "sampling" -> if (total > 0) {
                    "Adım $done/$total" +
                        if (stepSeconds > 0f) " · %.0f sn/adım".format(Locale.US, stepSeconds) else ""
                } else "Çiziliyor…"
                else -> "Aşama: $stage" + if (total > 0) " ($done/$total)" else ""
            }
            progressLine = line
            ui.post { updateProgressText() }
        }
    }

    private fun updateProgressText() {
        if (!generating) return
        val elapsed = (SystemClock.elapsedRealtime() - genStartMs) / 1000
        progressText.text = "$progressLine · geçen ${fmt(elapsed)}"
    }

    private fun fmt(totalSeconds: Long): String =
        "%d:%02d".format(Locale.US, totalSeconds / 60, totalSeconds % 60)

    // ----------------------------------------------------------------- Kaydet

    private fun saveToGallery() {
        val bmp = lastBitmap ?: return
        val name = "LocalSD_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LocalSD")
        }
        val uri: Uri? = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            toast("Kaydedilemedi.")
            return
        }
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            toast("Galeriye kaydedildi (Pictures/LocalSD).")
        } catch (e: Exception) {
            toast("Kaydedilemedi: ${e.message}")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
