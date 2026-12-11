package top.niunaijun.blackboxa.util

import android.os.Build
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.fake.frameworks.BAccountManager

/**
 * Membuat laporan teks tentang kondisi Layanan Google (GMS) supaya penyebab login gagal bisa
 * dilihat tanpa adb. Laporan TIDAK memuat nama/email akun, kata sandi, atau token.
 */
object GmsDiagnostic {

    private val PACKAGES = listOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending"
    )

    fun build(): String {
        val sb = StringBuilder()
        sb.appendLine("== Diagnosa GMS ==")
        sb.appendLine("Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("HP: ${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        sb.appendLine()

        sb.appendLine("-- Di HP (asli) --")
        for (pkg in PACKAGES + listOf("com.huawei.hwid", "com.huawei.appmarket")) {
            try {
                val info = BlackBoxCore.getPackageManager().getPackageInfo(pkg, 0)
                val splits = info.splitNames?.size ?: 0
                sb.appendLine("$pkg: ada, versi ${info.versionName}, split=$splits")
            } catch (t: Throwable) {
                sb.appendLine("$pkg: TIDAK ADA")
            }
        }
        sb.appendLine()

        sb.appendLine("-- Di ruang ganda --")
        try {
            val users = BlackBoxCore.get().users
            if (users.isNullOrEmpty()) {
                sb.appendLine("(belum ada pengguna ganda)")
            }
            users?.forEach { user ->
                val state = PACKAGES.joinToString(", ") { pkg ->
                    val ok = try {
                        BlackBoxCore.get().isInstalled(pkg, user.id)
                    } catch (t: Throwable) {
                        false
                    }
                    pkg.substringAfterLast('.') + "=" + (if (ok) "terpasang" else "belum")
                }
                sb.appendLine("User ${user.id}: $state")
            }
        } catch (t: Throwable) {
            sb.appendLine("Gagal membaca pengguna: ${t.javaClass.simpleName}: ${t.message}")
        }
        sb.appendLine()

        sb.appendLine("-- Authenticator akun terdaftar --")
        try {
            val types = BAccountManager.get().authenticatorTypes
            if (types == null || types.isEmpty()) {
                sb.appendLine("(kosong) -> login Google tidak akan menemukan penyedia akun")
            } else {
                types.forEach { sb.appendLine("${it.type} <- ${it.packageName}") }
                val hasGoogle = types.any { it.type == "com.google" }
                sb.appendLine(if (hasGoogle) "com.google: ADA" else "com.google: TIDAK ADA")
            }
        } catch (t: Throwable) {
            sb.appendLine("Gagal membaca authenticator: ${t.javaClass.simpleName}: ${t.message}")
        }
        return sb.toString()
    }
}
