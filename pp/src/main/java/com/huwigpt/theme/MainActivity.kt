package com.huwigpt.theme

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private var homeWallpaperFile: File? = null
    private var lockWallpaperFile: File? = null
    private var fontFile: File? = null
    private var customIconFile: File? = null
    private var currentPreviewBitmap: Bitmap? = null

    private lateinit var themeNameInput: EditText
    private lateinit var authorNameInput: EditText
    private lateinit var homeWallpaperPreview: ImageView
    private lateinit var lockWallpaperPreview: ImageView
    private lateinit var selectedFontLabel: TextView
    private lateinit var clockStyleGroup: RadioGroup
    private lateinit var iconShapeGroup: RadioGroup
    private lateinit var iconTintGroup: RadioGroup
    private lateinit var iconLivePreview: ImageView
    private lateinit var statusText: TextView
    private lateinit var crashLogView: TextView

    private val crashReporter: CrashReporter
        get() = (application as? HuwiGptApp)?.crashReporter ?: CrashReporter(applicationContext)

    private val pickHomeWallpaper = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        safeRun("выбор обоев рабочего стола") {
            val copied = copyUriToCache(uri, "picked_home_wallpaper.jpg")
            if (copied != null) {
                homeWallpaperFile = copied
                loadImageIntoView(copied, homeWallpaperPreview, 240)
                statusText.text = "Обои рабочего стола выбраны"
            } else {
                statusText.text = "Не удалось прочитать выбранный файл обоев"
            }
        }
    }

    private val pickLockWallpaper = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        safeRun("выбор обоев экрана блокировки") {
            val copied = copyUriToCache(uri, "picked_lock_wallpaper.jpg")
            if (copied != null) {
                lockWallpaperFile = copied
                loadImageIntoView(copied, lockWallpaperPreview, 240)
                statusText.text = "Обои экрана блокировки выбраны"
            } else {
                statusText.text = "Не удалось прочитать обои экрана блокировки"
            }
        }
    }

    private val pickFontLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        safeRun("выбор файла шрифта") {
            val rawName = resolveDisplayName(uri) ?: "custom_font.ttf"
            val cleanName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val copied = copyUriToCache(uri, cleanName)
            if (copied != null) {
                fontFile = copied
                selectedFontLabel.text = "Шрифт: ${copied.name}"
                statusText.text = "Шрифт подключён: ${copied.name}"
            } else {
                statusText.text = "Не удалось загрузить файл шрифта"
            }
        }
    }

    private val pickCustomIconLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        safeRun("выбор изображения иконки") {
            val copied = copyUriToCache(uri, "picked_custom_icon.png")
            if (copied != null) {
                customIconFile = copied
                refreshIconPreview()
                statusText.text = "Пользовательская иконка применена"
            } else {
                statusText.text = "Не удалось загрузить изображение иконки"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crashReporter.installGlobalHandler()

        safeRun("инициализация главного экрана") {
            setContentView(R.layout.activity_main)
            bindViews()
            bindListeners()
            refreshIconPreview()
            showCrashBannerIfPresent()
        }
    }

    override fun onDestroy() {
        currentPreviewBitmap?.let { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        currentPreviewBitmap = null
        super.onDestroy()
    }

    private fun bindViews() {
        themeNameInput = findViewById(R.id.themeNameInput)
        authorNameInput = findViewById(R.id.authorNameInput)
        homeWallpaperPreview = findViewById(R.id.homeWallpaperPreview)
        lockWallpaperPreview = findViewById(R.id.lockWallpaperPreview)
        selectedFontLabel = findViewById(R.id.selectedFontLabel)
        clockStyleGroup = findViewById(R.id.clockStyleGroup)
        iconShapeGroup = findViewById(R.id.iconShapeGroup)
        iconTintGroup = findViewById(R.id.iconTintGroup)
        iconLivePreview = findViewById(R.id.iconLivePreview)
        statusText = findViewById(R.id.statusText)
        crashLogView = findViewById(R.id.crashLogView)
    }

    private fun bindListeners() {
        findViewById<Button>(R.id.pickHomeWallpaperButton).setOnClickListener {
            pickHomeWallpaper.launch("image/*")
        }

        findViewById<Button>(R.id.pickLockWallpaperButton).setOnClickListener {
            pickLockWallpaper.launch("image/*")
        }

        findViewById<Button>(R.id.pickFontButton).setOnClickListener {
            pickFontLauncher.launch("*/*")
        }

        findViewById<Button>(R.id.pickCustomIconButton).setOnClickListener {
            pickCustomIconLauncher.launch("image/*")
        }

        iconShapeGroup.setOnCheckedChangeListener { _, _ ->
            safeRun("обновление формы иконки") { refreshIconPreview() }
        }

        iconTintGroup.setOnCheckedChangeListener { _, _ ->
            safeRun("обновление оттенка иконки") { refreshIconPreview() }
        }

        findViewById<Button>(R.id.exportThemeButton).setOnClickListener {
            safeRun("экспорт темы") { exportTheme() }
        }

        findViewById<Button>(R.id.viewCrashLogButton).setOnClickListener {
            safeRun("чтение лога сбоев") {
                crashLogView.text = crashReporter.readLastCrashReport()
            }
        }

        findViewById<Button>(R.id.clearCrashLogButton).setOnClickListener {
            safeRun("очистка лога сбоев") {
                crashReporter.clearCrashReport()
                crashLogView.text = "Лог сбоев очищен."
                statusText.text = "Журнал сбоев очищен"
            }
        }
    }

    private fun showCrashBannerIfPresent() {
        if (crashReporter.hasCrashReport()) {
            statusText.text = "Обнаружен отчёт о прошлом сбое — нажмите «Показать лог сбоя»"
            crashLogView.text = crashReporter.readLastCrashReport()
        }
    }

    private fun selectedIconShape(): IconShape = when (iconShapeGroup.checkedRadioButtonId) {
        R.id.shapeSquare -> IconShape.SQUARE
        R.id.shapeCircle -> IconShape.CIRCLE
        else -> IconShape.ROUNDED
    }

    private fun selectedClockStyle(): ClockStyle = when (clockStyleGroup.checkedRadioButtonId) {
        R.id.clockDigitalBold -> ClockStyle.DIGITAL_BOLD
        R.id.clockMinimal -> ClockStyle.MINIMAL_CLEAN
        R.id.clockClassicAnalog -> ClockStyle.CLASSIC_ANALOG
        else -> ClockStyle.DIGITAL_DEFAULT
    }

    private fun selectedIconTint(): Int? = when (iconTintGroup.checkedRadioButtonId) {
        R.id.tintBlue -> Color.argb(120, 37, 99, 235)
        R.id.tintTeal -> Color.argb(120, 13, 148, 136)
        R.id.tintAmber -> Color.argb(120, 217, 119, 6)
        else -> null
    }

    private fun refreshIconPreview() {
        val packager = ThemePackager(this)
        val sourceBitmap = customIconFile?.takeIf { it.exists() }?.let { file ->
            BitmapFactory.decodeFile(file.absolutePath)
        } ?: createPreviewSourceBitmap(192)

        val styled = packager.styleIconBitmap(
            source = sourceBitmap,
            shape = selectedIconShape(),
            tintColor = selectedIconTint(),
            outputSize = 192
        )

        if (sourceBitmap !== styled && !sourceBitmap.isRecycled) {
            sourceBitmap.recycle()
        }

        currentPreviewBitmap?.let { old ->
            if (!old.isRecycled) old.recycle()
        }
        currentPreviewBitmap = styled
        iconLivePreview.setImageBitmap(styled)
    }

    private fun createPreviewSourceBitmap(size: Int): Bitmap {
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
    }

    private fun exportTheme() {
        val rawName = themeNameInput.text.toString().trim().ifEmpty { "HuwiGptTheme" }
        val rawAuthor = authorNameInput.text.toString().trim().ifEmpty { "HuwiGptUser" }
        val safeBaseName = rawName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "HuwiGptTheme" }
        val fileName = "$safeBaseName.hwt"

        val config = ThemeConfig(
            themeName = rawName,
            authorName = rawAuthor,
            clockStyle = selectedClockStyle(),
            iconShape = selectedIconShape(),
            iconTintColor = selectedIconTint(),
            homeWallpaperFile = homeWallpaperFile,
            lockWallpaperFile = lockWallpaperFile,
            fontFile = fontFile,
            customIconSourceFile = customIconFile
        )

        val packager = ThemePackager(this)
        val validation = packager.validateConfig(config)
        if (!validation.isValid) {
            statusText.text = "Ошибка параметров: ${validation.errors.joinToString("; ")}"
            return
        }

        val tempArchive = File(cacheDir, "exports/$fileName")
        val summary = packager.buildThemeArchiveWithSummary(config, tempArchive)
        val savedLocation = saveArchiveToDownloads(summary.archiveFile, fileName)

        val warningSuffix = if (summary.warnings.isNotEmpty()) {
            " | Замечаний: ${summary.warnings.size}"
        } else {
            ""
        }

        statusText.text = if (savedLocation != null) {
            "Сохранено: $savedLocation (файлов: ${summary.entryCount}, ${summary.archiveBytes / 1024} КБ)$warningSuffix"
        } else {
            "Архив собран (${summary.archiveFile.absolutePath}), но запись в Загрузки не удалась$warningSuffix"
        }
    }

    private fun copyUriToCache(uri: Uri, targetName: String): File? {
        return try {
            val dir = File(cacheDir, "picked").apply { mkdirs() }
            val outFile = File(dir, targetName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            outFile
        } catch (ex: Exception) {
            crashReporter.recordCrash("copyUriToCache", ex)
            null
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadImageIntoView(file: File, targetView: ImageView, reqSize: Int) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > reqSize || opts.outHeight / sample > reqSize) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        if (bmp != null) {
            targetView.setImageBitmap(bmp)
        }
    }

    private fun saveArchiveToDownloads(sourceFile: File, fileName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                contentResolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                }
                "Downloads/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
                downloadsDir.mkdirs()
                val dest = File(downloadsDir, fileName)
                sourceFile.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        } catch (ex: Exception) {
            crashReporter.recordCrash("saveArchiveToDownloads", ex)
            null
        }
    }

    private inline fun safeRun(contextLabel: String, block: () -> Unit) {
        try {
            block()
        } catch (ex: Throwable) {
            crashReporter.recordCrash(contextLabel, ex)
            if (::statusText.isInitialized) {
                statusText.text = "Ошибка ($contextLabel): ${ex.message ?: ex.javaClass.simpleName}"
            }
            if (::crashLogView.isInitialized) {
                crashLogView.text = crashReporter.readLastCrashReport()
            }
        }
    }
}
