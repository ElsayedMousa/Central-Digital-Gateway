package com.graduates.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

/** تخزين محلي خاص بالتطبيق (SharedPreferences + filesDir). لا يُخزَّن أي رمز دخول أو كلمة مرور. */
class PrefsPersist(private val ctx: Context) : Persist {
    private val p = ctx.getSharedPreferences("gp_store", Context.MODE_PRIVATE)
    private fun f(k: String) = File(ctx.filesDir, "gp_" + k.filter { it.isLetterOrDigit() || it == '_' })
    override fun get(k: String): String? = p.getString(k, null)
    override fun put(k: String, v: String?) { p.edit().apply { if (v == null) remove(k) else putString(k, v) }.apply() }
    override fun readBytes(k: String): ByteArray? = f(k).takeIf { it.exists() }?.readBytes()
    override fun writeBytes(k: String, b: ByteArray?) { val x = f(k); if (b == null) x.delete() else x.writeBytes(b) }
}

/** قراءة الملفات والصور المختارة والتحقق منها قبل الرفع (النوع والحجم) — والسيرفر يتحقق مرة ثانية. */
object Media {
    class Picked(val name: String, val bytes: ByteArray)

    private fun queryName(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: (uri.lastPathSegment?.substringAfterLast('/') ?: "file")

    private fun readLimited(ctx: Context, uri: Uri, max: Int): ByteArray? {
        val out = ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
        ctx.contentResolver.openInputStream(uri)?.use { i -> while (true) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) return null } } ?: return ByteArray(0)
        return out.toByteArray()
    }

    /** مستند (PDF / Word / صورة) ≤ 5MB. */
    fun file(ctx: Context, uri: Uri): Pair<Picked?, String?> {
        val name = queryName(ctx, uri).replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(100)
        if (name.substringAfterLast('.', "").lowercase() !in Policy.FILE_EXT) return null to "الملف غير مدعوم (PDF / Word / صورة فقط)"
        val b = readLimited(ctx, uri, Policy.MAX_FILE) ?: return null to "حجم الملف أكبر من 5 ميجابايت"
        if (b.isEmpty()) return null to "الملف فارغ أو تعذرت قراءته"
        return Picked(name, b) to null
    }

    /** صورة شخصية: JPG/PNG/WEBP ≤ 2MB ← تصحيح الاتجاه ← قص مركزي مربع ← 512px ← JPEG. */
    fun avatar(ctx: Context, uri: Uri): Pair<ByteArray?, String?> {
        val mime = (ctx.contentResolver.getType(uri) ?: "").lowercase()
        if (mime !in setOf("image/jpeg", "image/jpg", "image/png", "image/webp")) return null to "الصيغة غير مدعومة (JPG / PNG / WEBP فقط)"
        val raw = readLimited(ctx, uri, Policy.MAX_AVATAR) ?: return null to "حجم الصورة أكبر من 2 ميجابايت"
        val bo = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(raw, 0, raw.size, bo)
        if (bo.outWidth <= 0 || bo.outHeight <= 0) return null to "تعذر قراءة الصورة"
        var ss = 1; while (maxOf(bo.outWidth, bo.outHeight) / ss > 1536) ss *= 2
        var bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = ss }) ?: return null to "تعذر قراءة الصورة"
        val rot = runCatching { when (ExifInterface(raw.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } }.getOrDefault(0f)
        if (rot != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
        val side = minOf(bmp.width, bmp.height)
        val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(sq, 512, 512, true)
        val bos = ByteArrayOutputStream(); out.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        return bos.toByteArray() to null
    }

    /** يفتح ملفًا منزّلًا بتطبيق مناسب عبر FileProvider (بدون صلاحيات تخزين). */
    fun open(ctx: Context, name: String, bytes: ByteArray) {
        val safe = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(80).ifBlank { "file" }
        val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }; val f = File(dir, safe).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val mime = when (safe.substringAfterLast('.', "").lowercase()) { "pdf" -> "application/pdf"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"
            "doc" -> "application/msword"; "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"; else -> "*/*" }
        try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
        catch (e: ActivityNotFoundException) { Repo.toast("لا يوجد تطبيق لفتح هذا الملف") }
    }
}

/** الصورة الشخصية الدائرية (أو 👤 عند عدم وجودها). */
@Composable fun Avatar(u: User?, size: Dp, bg: Color = Color(0xFFCFD8F3)) {
    val bytes = u?.let { Repo.avatars[it.id] }
    LaunchedEffect(u?.id, u?.avatarV) { u?.let { Repo.ensureAvatar(it) } }
    val bmp = remember(bytes) { bytes?.let { b -> runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() } }
    Box(Modifier.size(size).clip(CircleShape).background(bg), Alignment.Center) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text("👤", fontSize = (size.value * .46f).sp)
    }
}
