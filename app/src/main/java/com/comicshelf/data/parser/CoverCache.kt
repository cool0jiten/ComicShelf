package com.comicshelf.data.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.comicshelf.data.local.ComicFormat
import com.github.junrar.Archive
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.zip.ZipInputStream
import androidx.core.net.toUri
import androidx.core.graphics.scale
import java.io.BufferedInputStream

object CoverCache {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val lockedUris: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private const val MAX_COVER_ENTRY_BYTES = 35 * 1024 * 1024 // 35 MB safety cap

    sealed class CoverResult {
        data class Ready(val file: File) : CoverResult()
        data object PasswordProtected : CoverResult()
        data object Unavailable : CoverResult()
    }

    private sealed interface PdfCoverOutcome {
        data class Rendered(val bitmap: Bitmap) : PdfCoverOutcome
        data object Locked : PdfCoverOutcome
        data object Failed : PdfCoverOutcome
    }

    fun fileFor(context: Context, comicUri: String): File {
        val dir = File(context.cacheDir, "covers").apply { mkdirs() }
        val key = comicUri.hashCode().toUInt().toString(16)
        return File(dir, "$key.webp")
    }

    private fun lockedMarkerFor(context: Context, comicUri: String): File {
        val dir = File(context.cacheDir, "covers").apply { mkdirs() }
        val key = comicUri.hashCode().toUInt().toString(16)
        return File(dir, "$key.locked")
    }

    fun isLocked(comicUri: String): Boolean = comicUri in lockedUris

    fun clearLockedCache(context: Context? = null) {
        lockedUris.clear()
        if (context != null) {
            val dir = File(context.cacheDir, "covers")
            dir.listFiles()?.filter { it.extension == "locked" }?.forEach { it.delete() }
        }
    }

    fun extractIfMissing(
        context: Context,
        comicUri: String,
        format: ComicFormat
    ): File? = when (val result = extractResult(context, comicUri, format)) {
        is CoverResult.Ready -> result.file
        CoverResult.PasswordProtected, CoverResult.Unavailable -> null
    }

    fun extractResult(
        context: Context,
        comicUri: String,
        format: ComicFormat
    ): CoverResult {
        if (comicUri in lockedUris) return CoverResult.PasswordProtected

        val markerFile = lockedMarkerFor(context, comicUri)
        if (markerFile.exists()) {
            lockedUris.add(comicUri)
            return CoverResult.PasswordProtected
        }

        val outFile = fileFor(context, comicUri)
        if (outFile.exists() && outFile.length() > 0L) {
            return CoverResult.Ready(outFile)
        }

        val uri = comicUri.toUri()
        val bitmap: Bitmap = when (format) {
            ComicFormat.PDF -> when (val outcome = renderPdfCover(context, uri)) {
                is PdfCoverOutcome.Rendered -> outcome.bitmap
                PdfCoverOutcome.Locked -> {
                    markLocked(comicUri, markerFile)
                    return CoverResult.PasswordProtected
                }
                PdfCoverOutcome.Failed -> return CoverResult.Unavailable
            }

            ComicFormat.CBZ -> extractZipCover(context, uri)
            ComicFormat.CBR -> extractRarCover(context, uri)
        } ?: return CoverResult.Unavailable

        return try {
            val scaled = scaleDown(bitmap, targetWidth = 360)
            if (scaled !== bitmap) bitmap.recycle()
            FileOutputStream(outFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.WEBP, 82, out)
            }
            scaled.recycle()
            CoverResult.Ready(outFile)
        } catch (_: Exception) {
            outFile.delete()
            CoverResult.Unavailable
        }
    }

    private fun markLocked(comicUri: String, markerFile: File) {
        lockedUris.add(comicUri)
        runCatching { markerFile.createNewFile() }
    }

    private fun renderPdfCover(context: Context, uri: Uri): PdfCoverOutcome {
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (_: SecurityException) {
            return PdfCoverOutcome.Locked
        } catch (_: Exception) {
            return PdfCoverOutcome.Failed
        } ?: return PdfCoverOutcome.Failed

        return try {
            pfd.use { fd ->
                PdfRenderer(fd).use { pdf ->
                    if (pdf.pageCount <= 0) return PdfCoverOutcome.Failed
                    pdf.openPage(0).use { page ->
                        val ratio = 360f / page.width.coerceAtLeast(1)
                        val w = 360
                        val h = (page.height * ratio).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        PdfCoverOutcome.Rendered(bmp)
                    }
                }
            }
        } catch (_: SecurityException) {
            PdfCoverOutcome.Locked
        } catch (_: Exception) {
            PdfCoverOutcome.Failed
        }
    }

    private fun extractZipCover(context: Context, uri: Uri): Bitmap? {
        val tempCover = File(context.cacheDir, "covers/.tmp_zip_${Thread.currentThread().id}.img")
        tempCover.parentFile?.mkdirs()

        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            var hasCandidate = false

            input.use { raw ->
                ZipInputStream(BufferedInputStream(raw, 64 * 1024)).use { zip ->
                    var bestName: String? = null
                    val buffer = ByteArray(64 * 1024)

                    while (true) {
                        val entry = try {
                            zip.nextEntry
                        } catch (_: OutOfMemoryError) {
                            return null
                        } ?: break

                        if (!entry.isDirectory) {
                            val name = entry.name
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (ext in imageExtensions && !name.startsWith("__MACOSX/")) {
                                val isEarlier = bestName == null || name.compareTo(bestName, ignoreCase = true) < 0
                                if (isEarlier) {
                                    val copied = copyEntryToFileCapped(zip, tempCover, buffer, MAX_COVER_ENTRY_BYTES)
                                    if (copied) {
                                        bestName = name
                                        hasCandidate = true
                                    }
                                }
                            }
                        }
                        runCatching { zip.closeEntry() }
                    }
                }
            }

            if (!hasCandidate || !tempCover.exists()) return null
            decodeSampledBitmap(tempCover, reqWidth = 360)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { tempCover.delete() }
        }
    }

    private fun extractRarCover(context: Context, uri: Uri): Bitmap? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { raw ->
                Archive(raw.buffered()).use { archive ->
                    val header = archive.fileHeaders
                        .filter { !it.isDirectory }
                        .filter { it.fileName.substringAfterLast('.', "").lowercase() in imageExtensions }
                        .minByOrNull { it.fileName.lowercase() }
                        ?: return null
                    archive.getInputStream(header).use { entryStream ->
                        BitmapFactory.decodeStream(entryStream)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleDown(bitmap: Bitmap, targetWidth: Int): Bitmap {
        if (bitmap.width <= targetWidth) return bitmap
        val targetHeight = (bitmap.height * (targetWidth.toFloat() / bitmap.width))
            .toInt()
            .coerceAtLeast(1)
        return bitmap.scale(targetWidth, targetHeight)
    }

    private fun copyEntryToFileCapped(
        zip: ZipInputStream,
        target: File,
        buffer: ByteArray,
        maxBytes: Int
    ): Boolean {
        var total = 0
        return try {
            FileOutputStream(target).use { out ->
                while (true) {
                    val read = zip.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) return false
                    out.write(buffer, 0, read)
                }
            }
            total > 0
        } catch (_: Exception) {
            runCatching { target.delete() }
            false
        }
    }

    private fun decodeSampledBitmap(file: File, reqWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= reqWidth) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565 // lower RAM for thumbnails
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }
}