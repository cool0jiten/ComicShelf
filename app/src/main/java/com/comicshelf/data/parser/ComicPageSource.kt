package com.comicshelf.data.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.comicshelf.data.local.ComicFormat
import com.github.junrar.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ComicPageSource : Closeable {
    val pageCount: Int
    suspend fun loadPage(index: Int, reqWidth: Int = 1440): Bitmap?
}

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp")

private fun String.isImageEntry(): Boolean {
    val ext = substringAfterLast('.', "").lowercase()
    return ext in IMAGE_EXTENSIONS && !contains("__MACOSX")
}

object ComicSourceFactory {
    suspend fun open(context: Context, uri: Uri, format: ComicFormat): ComicPageSource =
        withContext(Dispatchers.IO) {
            when (format) {
                ComicFormat.PDF -> PdfPageSource(context, uri)
                ComicFormat.CBZ -> CbzPageSource(context, uri)
                ComicFormat.CBR -> CbrPageSource(context, uri)
            }
        }
}

/** 1. PDF Renderer (built-in Android API, zero extra libs) */
class PdfPageSource(context: Context, uri: Uri) : ComicPageSource {
    private val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
        ?: throw IllegalStateException("Unable to open PDF descriptor")
    private val renderer = PdfRenderer(pfd)
    private val renderMutex = Mutex()

    override val pageCount: Int get() = renderer.pageCount

    override suspend fun loadPage(index: Int, reqWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (index !in 0 until pageCount) return@withContext null
        renderMutex.withLock {
            try {
                renderer.openPage(index).use { page ->
                    val targetWidth = reqWidth.coerceIn(360, 2048)
                    val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    override fun close() {
        try { renderer.close() } catch (_: Exception) {}
        try { pfd.close() } catch (_: Exception) {}
    }
}
/** 2. CBZ (ZIP) Archive Reader - caches extracted pages in temp cache dir */
class CbzPageSource(context: Context, uri: Uri) : ComicPageSource {
    private val cacheDir = File(context.cacheDir, "cbz_${uri.toString().hashCode()}").apply { mkdirs() }
    private val pageFiles: List<File>

    init {
        val existing = cacheDir.listFiles()?.filter { it.isFile && it.name.isImageEntry() }
            ?.sortedWith(compareBy(NaturalOrderComparator) { it.name }) ?: emptyList()

        pageFiles = if (existing.isNotEmpty()) {
            existing
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.isImageEntry()) {
                            val safeName = entry.name.replace("/", "_").replace("\\", "_")
                            val outFile = File(cacheDir, safeName)
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            cacheDir.listFiles()?.filter { it.isFile && it.name.isImageEntry() }
                ?.sortedWith(compareBy(NaturalOrderComparator) { it.name }) ?: emptyList()
        }
    }

    override val pageCount: Int get() = pageFiles.size

    override suspend fun loadPage(index: Int, reqWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val file = pageFiles.getOrNull(index) ?: return@withContext null
        decodeSampledBitmap(file, reqWidth)
    }

    override fun close() {
        // Keep cache for instant resume; clear via Settings "Clear Cache"
    }
}

/** 3. CBR (RAR) Archive Reader using junrar */
class CbrPageSource(context: Context, uri: Uri) : ComicPageSource {
    private val cacheDir = File(context.cacheDir, "cbr_${uri.toString().hashCode()}").apply { mkdirs() }
    private val pageFiles: List<File>

    init {
        val existing = cacheDir.listFiles()?.filter { it.isFile && it.name.isImageEntry() }
            ?.sortedWith(compareBy(NaturalOrderComparator) { it.name }) ?: emptyList()

        pageFiles = if (existing.isNotEmpty()) {
            existing
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                Archive(stream).use { archive ->
                    var header = archive.nextFileHeader()
                    while (header != null) {
                        val name = header.fileName
                        if (!header.isDirectory && name.isImageEntry()) {
                            val safeName = name.replace("/", "_").replace("\\", "_")
                            val outFile = File(cacheDir, safeName)
                            FileOutputStream(outFile).use { fos -> archive.extractFile(header, fos) }
                        }
                        header = archive.nextFileHeader()
                    }
                }
            }
            cacheDir.listFiles()?.filter { it.isFile && it.name.isImageEntry() }
                ?.sortedWith(compareBy(NaturalOrderComparator) { it.name }) ?: emptyList()
        }
    }

    override val pageCount: Int get() = pageFiles.size

    override suspend fun loadPage(index: Int, reqWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        val file = pageFiles.getOrNull(index) ?: return@withContext null
        decodeSampledBitmap(file, reqWidth)
    }

    override fun close() {}
}

/** Downsamples giant comic pages so the app never hits OutOfMemoryError */
private fun decodeSampledBitmap(file: File, reqWidth: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, options)

    var sampleSize = 1
    while (options.outWidth / sampleSize > reqWidth * 2) {
        sampleSize *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sampleSize }
    )
}