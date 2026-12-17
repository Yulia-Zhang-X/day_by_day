package com.growtharchive.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.growtharchive.domain.newId
import java.io.File
import java.security.MessageDigest
import kotlin.math.max

/** Copy original bytes, never store image data in SQL/JSON. All calls on IO under repository lock. */
class MediaRepository(private val context: Context, mediaRoot: File = File(context.filesDir, "media")) {
    private val root = mediaRoot.apply { mkdirs() }
    private val staging = File(root, "staging").apply { mkdirs() }
    fun file(path: String): File = File(root, path).also { require(it.canonicalPath.startsWith(root.canonicalPath + File.separator)) }
    fun prepare(uri: Uri): Asset {
        val tmp = File(staging, newId())
        var thumbnail: File? = null
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var bytes = 0L
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取图片" }
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64*1024)
                    while (true) { val n = input.read(buf); if (n < 0) break; bytes += n; require(bytes <= 100L*1024*1024) { "单张图片超过100MB" }; digest.update(buf,0,n); out.write(buf,0,n) }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法解码图片" }
            val mime = bounds.outMimeType ?: "image/jpeg"
            val ext = when(mime) { "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "image/heif", "image/heic" -> "heic"; "image/jpeg" -> "jpg"; else -> "img" }
            val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val originalPath = "original/$sha.$ext"; val thumbPath = "thumb/$sha.webp"
            val orig = file(originalPath); val thumb = file(thumbPath)
            orig.parentFile!!.mkdirs(); thumb.parentFile!!.mkdirs()
            if (!thumb.exists()) {
                var sample = 1; while (max(bounds.outWidth,bounds.outHeight)/sample > 1024) sample *= 2
                val bm = requireNotNull(BitmapFactory.decodeFile(tmp.path, BitmapFactory.Options().apply { inSampleSize=sample })) { "缩略图生成失败" }
                val format = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                thumbnail = File(staging, newId()); try { thumbnail.outputStream().use { check(bm.compress(format, 85, it)) } } finally { bm.recycle() }
                check(thumbnail.renameTo(thumb)) { "缩略图写入失败" }
            }
            if (!orig.exists()) check(tmp.renameTo(orig)) { "原图写入失败" }
            return Asset(newId(),sha,mime,bytes,originalPath,thumbPath,bounds.outWidth,bounds.outHeight)
        } finally { tmp.delete(); thumbnail?.delete() }
    }
    /** Called only when no import is running, after transaction or on cold start. */
    fun cleanOrphans(assets: List<Asset>) {
        val keep = assets.flatMap { listOf(it.relativePath,it.thumbPath) }.toSet()
        listOf("original","thumb","staging").forEach { dir -> File(root,dir).listFiles()?.filter { "$dir/${it.name}" !in keep }?.forEach { it.delete() } }
    }
}
