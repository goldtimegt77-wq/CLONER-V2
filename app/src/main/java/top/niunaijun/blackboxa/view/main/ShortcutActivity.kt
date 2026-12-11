package top.niunaijun.blackboxa.view.main

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.util.PlayStoreUtil

/**
 * Pintu masuk untuk pintasan layar depan. Tidak menampilkan UI: langsung membuka aplikasi ganda
 * lalu menutup diri. Memakai Activity biasa + tema transparan (bukan AppCompat) supaya tidak ada
 * kilatan layar putih dan tidak crash bila dipanggil saat aplikasi induk belum berjalan.
 */
class ShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Pintasan Play Store: buka aplikasi ASLI di HP utama (bukan di ruang ganda).
        val hostPkg = intent?.getStringExtra("host_pkg")
        if (!hostPkg.isNullOrEmpty()) {
            if (!PlayStoreUtil.launch(this)) {
                Toast.makeText(
                    this,
                    "Toko aplikasi tidak ditemukan. Buka aplikasi Penggandaan > menu > Play Store untuk panduan.",
                    Toast.LENGTH_LONG
                ).show()
            }
            finish()
            return
        }

        val pkg = intent?.getStringExtra("pkg")
        val userId = intent?.getIntExtra("userId", 0) ?: 0

        var launched = false
        if (!pkg.isNullOrEmpty()) {
            try {
                launched = BlackBoxCore.get().launchApk(pkg, userId)
            } catch (t: Throwable) {
                Log.e(TAG, "Gagal membuka $pkg (user $userId): ${t.message}", t)
            }
        } else {
            Log.w(TAG, "Pintasan tanpa nama paket")
        }

        if (!launched) {
            Toast.makeText(this, R.string.start_fail, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        private const val TAG = "ShortcutActivity"
    }
}
