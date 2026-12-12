package com.graduates.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * فحص سلامة التطبيق: في نسخة الإصدار يقارن بصمة شهادة توقيع الـ APK ببصمة مفتاحك (EXPECTED_CERT_SHA256).
 * إن تغيّر التوقيع (نسخة معدّلة أو معاد توقيعها) يُغلق التطبيق. السيرفر يبقى هو المرجع الأمني الحقيقي.
 */
object Integrity {
    fun ok(ctx: Context): Boolean {
        val expected = BuildConfig.EXPECTED_CERT_SHA256.replace(":", "").trim().lowercase()
        if (expected.isEmpty() || BuildConfig.DEBUG) return true
        return runCatching {
            val pm = ctx.packageManager
            val sigs = if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            else @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
            sigs != null && sigs.any { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } == expected }
        }.getOrDefault(false)
    }
}
