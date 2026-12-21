package com.huwigpt.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min

enum class IconShape(val wireName: String, val displayNameRu: String) {
    SQUARE("square", "Квадрат"),
    ROUNDED("rounded", "Скругленный"),
    CIRCLE("circle", "Круг")
}

enum class ClockStyle(val wireName: String, val displayNameRu: String) {
    DIGITAL_DEFAULT("digital_default", "Цифровые по умолчанию"),
    DIGITAL_BOLD("digital_bold", "Крупные цифровые"),
    MINIMAL_CLEAN("minimal_clean", "Минимализм"),
    CLASSIC_ANALOG("classic_analog", "Классические")
}

data class ThemeConfig(
    val themeName: String = "HuwiGptTheme",
    val authorName: String = "HuwiGptUser",
    val versionCode: Int = 1,
    val clockStyle: ClockStyle = ClockStyle.DIGITAL_DEFAULT,
    val iconShape: IconShape = IconShape.ROUNDED,
    val iconTintColor: Int? = null,
    val homeWallpaperFile: File? = null,
    val lockWallpaperFile: File? = null,
    val fontFile: File? = null,
    val customIconSourceFile: File? = null,
    val iconSizePx: Int = 192,
    val includeLockFhdPlaceholder: Boolean = true
)

data class ValidationResult(
    val isValid: Boolean,
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList()
)

data class PackageBuildSummary(
    val archiveFile: File,
    val entryCount: Int,
    val totalUncompressedBytes: Long,
    val archiveBytes: Long,
    val warnings: List<String>
)

class ThemePackager(private val context: Context) {

    fun validateConfig(config: ThemeConfig): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val trimmedName = config.themeName.trim()
        if (trimmedName.isEmpty()) {
            errors.add("Название темы не может быть пустым.")
        } else if (trimmedName.length > 64) {
            warnings.add("Название темы длиннее 64 символов — часть оболочек может обрезать его.")
        }

        if (config.iconSizePx < 48 || config.iconSizePx > 1024) {
            errors.add("Размер иконки должен быть в диапазоне от 48 до 1024 px.")
        }

        val homeFile = config.homeWallpaperFile
        if (homeFile != null) {
            if (!homeFile.exists() || !homeFile.isFile) {
                warnings.add("Файл обоев рабочего стола не найден — будет пропущен.")
            } else if (!isDecodableImage(homeFile)) {
                warnings.add("Файл обоев рабочего стола не распознан как корректное изображение.")
            }
        } else {
            warnings.add("Обои рабочего стола не выбраны (wallpaper/home_wallpaper_0.jpg не добавлен).")
        }

        val lockFile = config.lockWallpaperFile
        if (lockFile != null) {
            if (!lockFile.exists() || !lockFile.isFile) {
                warnings.add("Файл обоев экрана блокировки не найден — будет пропущен.")
            } else if (!isDecodableImage(lockFile)) {
                warnings.add("Файл обоев экрана блокировки не распознан как корректное изображение.")
            }
        } else {
            warnings.add("Обои экрана блокировки не выбраны (unlock/lockscreen/bg.jpg не добавлен).")
        }

        val fontFile = config.fontFile
        if (fontFile != null) {
            if (!fontFile.exists() || !fontFile.isFile) {
                warnings.add("Файл шрифта не найден — будет пропущен.")
            } else if (!fontFile.name.lowercase().endsWith(".ttf") &&
                !fontFile.name.lowercase().endsWith(".otf")
            ) {
                warnings.add("Шрифт имеет нестандартное расширение (${fontFile.extension}); рекомендуется .ttf или .otf.")
            }
        }

        val customIcon = config.customIconSourceFile
        if (customIcon != null && (!customIcon.exists() || !isDecodableImage(customIcon))) {
            warnings.add("Исходная иконка повреждена или нечитаема — будет использована базовая иконка HuwiGpt.")
        }

        return ValidationResult(
            isValid = errors.isEmpty(),
            warnings = warnings,
            errors = errors
        )
    }

    fun buildThemeArchiveWithSummary(
        config: ThemeConfig,
        outputFile: File
    ): PackageBuildSummary {
        val validation = validateConfig(config)
        require(validation.isValid) {
            "Некорректная конфигурация темы: ${validation.errors.joinToString(" ")}"
        }

        val stagingDir = File(context.cacheDir, "huwigpt_staging_${System.currentTimeMillis()}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        try {
            writeThemeManifestXml(stagingDir, config)
            copyHomeWallpaper(stagingDir, config.homeWallpaperFile)
            copyLockWallpaper(stagingDir, config.lockWallpaperFile)
            copyFontFile(stagingDir, config.fontFile)
            generateIconSet(stagingDir, config)

            if (config.includeLockFhdPlaceholder) {
                writeLockFhdReadme(stagingDir, config)
            }

            outputFile.parentFile?.mkdirs()
            val stats = zipDirectoryWithStats(stagingDir, outputFile)
            val verifiedEntries = countEntriesInArchive(outputFile)

            return PackageBuildSummary(
                archiveFile = outputFile,
                entryCount = verifiedEntries,
                totalUncompressedBytes = stats.first,
                archiveBytes = outputFile.length(),
                warnings = validation.warnings
            )
        } finally {
            try {
                stagingDir.deleteRecursively()
            } catch (_: Exception) {
                // Очистка временной папки не должна ломать результат сборки
            }
        }
    }

    fun buildThemeArchive(config: ThemeConfig, outputFile: File): File {
        return buildThemeArchiveWithSummary(config, outputFile).archiveFile
    }

    private fun writeThemeManifestXml(stagingDir: File, config: ThemeConfig) {
        val cleanName = config.themeName.trim().ifEmpty { "HuwiGptTheme" }
        val cleanAuthor = config.authorName.trim().ifEmpty { "HuwiGptUser" }
        val tintHex = config.iconTintColor?.let { formatArgbHex(it) } ?: "none"
        val hasHome = if (config.homeWallpaperFile?.exists() == true) "true" else "false"
        val hasLock = if (config.lockWallpaperFile?.exists() == true) "true" else "false"
        val fontName = config.fontFile?.takeIf { it.exists() }?.name ?: ""

        val xmlContent = buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("""<HuwiGptTheme version="${config.versionCode}">""")
            appendLine("""    <meta name="${escapeXml(cleanName)}" author="${escapeXml(cleanAuthor)}" />""")
            appendLine("""    <clock style="${escapeXml(config.clockStyle.wireName)}" />""")
            appendLine("""    <icons shape="${escapeXml(config.iconShape.wireName)}" tint="$tintHex" size="${config.iconSizePx}" />""")
            appendLine("""    <wallpapers homeEnabled="$hasHome" lockEnabled="$hasLock" />""")
            appendLine("""    <font file="${escapeXml(fontName)}" />""")
            appendLine("""</HuwiGptTheme>""")
        }

        File(stagingDir, "theme.xml").writeText(xmlContent, Charsets.UTF_8)
    }

    private fun copyHomeWallpaper(stagingDir: File, source: File?) {
        if (source == null || !source.exists() || !source.isFile) return
        val target = File(stagingDir, "wallpaper/home_wallpaper_0.jpg")
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = true)
    }

    private fun copyLockWallpaper(stagingDir: File, source: File?) {
        if (source == null || !source.exists() || !source.isFile) return
        val target = File(stagingDir, "unlock/lockscreen/bg.jpg")
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = true)
    }

    private fun copyFontFile(stagingDir: File, source: File?) {
        if (source == null || !source.exists() || !source.isFile) return
        val safeFontName = sanitizeFileName(source.name).ifEmpty { "custom_font.ttf" }
        val target = File(stagingDir, "fonts/$safeFontName")
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = true)
    }

    private fun writeLockFhdReadme(stagingDir: File, config: ThemeConfig) {
        val fhdDir = File(stagingDir, "unlock/FHD").apply { mkdirs() }
        val infoFile = File(fhdDir, "huwigpt_lock_info.txt")
        infoFile.writeText(
            buildString {
                appendLine("Theme: ${config.themeName}")
                appendLine("Clock style: ${config.clockStyle.wireName}")
                appendLine("Icon shape: ${config.iconShape.wireName}")
            },
            Charsets.UTF_8
        )
    }

    private fun generateIconSet(stagingDir: File, config: ThemeConfig) {
        val baseBitmap = loadBaseIconBitmap(config.customIconSourceFile, config.iconSizePx)
        val styledBitmap = styleIconBitmap(
            source = baseBitmap,
            shape = config.iconShape,
            tintColor = config.iconTintColor,
            outputSize = config.iconSizePx
        )

        val iconsDir = File(stagingDir, "icons").apply { mkdirs() }
        val sampleFile = File(iconsDir, "sample_icon.png")
        writeBitmapPng(styledBitmap, sampleFile)

        val previewFile = File(iconsDir, "preview_${config.iconShape.wireName}.png")
        writeBitmapPng(styledBitmap, previewFile)

        if (baseBitmap !== styledBitmap) {
            baseBitmap.recycle()
        }
        styledBitmap.recycle()
    }

    private fun loadBaseIconBitmap(customSource: File?, targetSize: Int): Bitmap {
        if (customSource != null && customSource.exists() && customSource.isFile) {
            val decoded = decodeSampledBitmap(customSource, targetSize, targetSize)
            if (decoded != null) {
                return decoded
            }
        }
        return createDefaultHuwiGptIcon(targetSize)
    }

    fun styleIconBitmap(
        source: Bitmap,
        shape: IconShape,
        tintColor: Int?,
        outputSize: Int = min(source.width, source.height).coerceAtLeast(1)
    ): Bitmap {
        val safeSize = max(1, outputSize)
        val squared = Bitmap.createScaledBitmap(source, safeSize, safeSize, true)
        val output = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val clipPath = buildShapePath(shape, safeSize.toFloat())

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(squared, 0f, 0f, null)

        if (tintColor != null) {
            val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_ATOP)
            }
            canvas.drawBitmap(squared, 0f, 0f, overlayPaint)
        }
        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, safeSize * 0.02f)
            color = Color.argb(65, 255, 255, 255)
        }
        canvas.drawPath(clipPath, borderPaint)

        if (squared !== source && !squared.isRecycled) {
            squared.recycle()
        }
        return output
    }

    private fun buildShapePath(shape: IconShape, size: Float): Path {
        return Path().apply {
            val rect = RectF(0f, 0f, size, size)
            when (shape) {
                IconShape.SQUARE -> addRect(rect, Path.Direction.CW)
                IconShape.ROUNDED -> {
                    val radius = size * 0.22f
                    addRoundRect(rect, radius, radius, Path.Direction.CW)
                }
                IconShape.CIRCLE -> addCircle(
                    size / 2f,
                    size / 2f,
                    size / 2f,
                    Path.Direction.CW
                )
            }
        }
    }

    private fun createDefaultHuwiGptIcon(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.drawColor(Color.parseColor("#1E293B"))

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
        }
        canvas.drawCircle(size * 0.5f, size * 0.5f, size * 0.36f, badgePaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = size * 0.30f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val textY = size * 0.5f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("HG", size * 0.5f, textY, textPaint)

        return bitmap
    }

    private fun writeBitmapPng(bitmap: Bitmap, targetFile: File) {
        FileOutputStream(targetFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun isDecodableImage(file: File): Boolean {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth > 0 && opts.outHeight > 0
        } catch (_: Exception) {
            false
        }
    }

    private fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var inSampleSize = 1
            if (bounds.outHeight > reqHeight || bounds.outWidth > reqWidth) {
                val halfHeight = bounds.outHeight / 2
                val halfWidth = bounds.outWidth / 2
                while ((halfHeight / inSampleSize) >= reqHeight &&
                    (halfWidth / inSampleSize) >= reqWidth
                ) {
                    inSampleSize *= 2
                }
            }

            val decodeOpts = BitmapFactory.Options().apply {
                this.inSampleSize = max(1, inSampleSize)
                preferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun zipDirectoryWithStats(sourceDir: File, outFile: File): Pair<Long, Int> {
        var uncompressedTotal = 0L
        var fileCount = 0

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
            sourceDir.walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.path }
                .forEach { file ->
                    val entryName = file.relativeTo(sourceDir).path.replace("\\", "/")
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                            uncompressedTotal += read
                        }
                    }
                    zos.closeEntry()
                    fileCount++
                }
        }
        return uncompressedTotal to fileCount
    }

    private fun countEntriesInArchive(archiveFile: File): Int {
        if (!archiveFile.exists()) return 0
        var count = 0
        try {
            ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        count++
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (_: Exception) {
            return 0
        }
        return count
    }

    private fun formatArgbHex(color: Int): String = String.format("#%08X", color)

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun escapeXml(value: String): String =
        value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
