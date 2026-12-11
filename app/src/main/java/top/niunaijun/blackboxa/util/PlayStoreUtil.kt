package top.niunaijun.blackboxa.util

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import com.afollestad.materialdialogs.MaterialDialog
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.view.main.ShortcutActivity

/**
 * Jalur resmi untuk memasang aplikasi: toko ASLI di HP utama memasang aplikasi ke HP (berjalan
 * normal), lalu aplikasi itu muncul di daftar untuk digandakan.
 *
 * - HP dengan GMS            -> Google Play Store
 * - HP Huawei tanpa GMS      -> Huawei AppGallery (bagian dari Huawei Mobile Services/HMS, alternatif
 *                               resmi dari Huawei)
 * - Lainnya                  -> panduan
 * Tidak memakai toko di dalam ruang ganda, jadi tidak bergantung pada login GMS ruang ganda.
 */
object PlayStoreUtil {

    private const val TAG = "PlayStoreUtil"
    const val PLAY_STORE_PKG = "com.android.vending"
    private const val GMS_PKG = "com.google.android.gms"
    const val APPGALLERY_PKG = "com.huawei.appmarket"
    private const val ICON_SIZE = 192

    private fun hasPackage(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (t: Throwable) {
        false
    }

    private fun canLaunch(context: Context, pkg: String): Boolean = try {
        context.packageManager.getLaunchIntentForPackage(pkg) != null
    } catch (t: Throwable) {
        false
    }

    /** True bila HP punya Play Store dan Google Play Services. */
    fun isAvailable(context: Context): Boolean =
        hasPackage(context, GMS_PKG) && canLaunch(context, PLAY_STORE_PKG)

    /** True bila HP punya Huawei AppGallery. */
    fun isAppGalleryAvailable(context: Context): Boolean = canLaunch(context, APPGALLERY_PKG)

    /** Paket toko yang dipakai di HP ini, atau null bila tidak ada. */
    fun storePackage(context: Context): String? = when {
        isAvailable(context) -> PLAY_STORE_PKG
        isAppGalleryAvailable(context) -> APPGALLERY_PKG
        else -> null
    }

    private fun storeName(pkg: String) = if (pkg == APPGALLERY_PKG) "AppGallery" else "Play Store"

    /** Membuka toko aplikasi di HP utama. False bila tidak ada. */
    fun launch(context: Context): Boolean {
        return try {
            val pkg = storePackage(context) ?: return false
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Gagal membuka toko aplikasi: ${t.message}", t)
            false
        }
    }

    fun createShortcut(context: Context) {
        val pkg = storePackage(context)
        if (pkg == null) {
            showNoStoreDialog(context)
            return
        }
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            toast(R.string.cannot_create_shortcut)
            return
        }
        try {
            val name = storeName(pkg)
            val intent = Intent(context, ShortcutActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .putExtra("host_pkg", pkg)

            val bitmap = try {
                context.packageManager.getApplicationIcon(pkg).toBitmap(ICON_SIZE, ICON_SIZE)
            } catch (t: Throwable) {
                null
            }
            val icon = if (bitmap != null) IconCompat.createWithBitmap(bitmap)
            else IconCompat.createWithResource(context, R.mipmap.ic_launcher)

            val info = ShortcutInfoCompat.Builder(context, "store_host_$pkg")
                .setIntent(intent)
                .setShortLabel(name)
                .setLongLabel(name)
                .setIcon(icon)
                .build()
            if (!ShortcutManagerCompat.requestPinShortcut(context, info, null)) {
                toast(R.string.cannot_create_shortcut)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Gagal membuat pintasan toko: ${t.message}", t)
            toast(R.string.cannot_create_shortcut)
        }
    }

    /** Dialog menu toko aplikasi (dipanggil dari menu utama). */
    fun showDialog(context: Context) {
        val pkg = storePackage(context)
        if (pkg == null) {
            showNoStoreDialog(context)
            return
        }
        val name = storeName(pkg)
        val extra = if (pkg == APPGALLERY_PKG) {
            "HP ini memakai layanan Huawei (HMS), jadi toko yang dipakai adalah AppGallery. " +
                    "Aplikasi yang butuh layanan Google bisa tidak berjalan penuh.\n\n"
        } else ""
        MaterialDialog(context).show {
            title(text = name)
            message(
                text = extra + "Pasang aplikasi lewat $name di HP utama (berjalan normal). " +
                        "Setelah selesai, kembali ke sini lalu tambahkan aplikasinya ke daftar " +
                        "untuk digandakan."
            )
            positiveButton(text = "Buka $name") {
                if (!launch(context)) showNoStoreDialog(context)
            }
            negativeButton(text = "Pasang pintasan") { createShortcut(context) }
            neutralButton(R.string.cancel)
        }
    }

    /** Panduan bila HP tidak punya toko aplikasi yang bisa dipakai. */
    fun showNoStoreDialog(context: Context) {
        MaterialDialog(context).show {
            title(text = "Toko aplikasi tidak ditemukan")
            message(text = NO_STORE_MESSAGE)
            positiveButton(R.string.done)
        }
    }

    const val NO_STORE_MESSAGE =
        "Play Store (GMS) maupun Huawei AppGallery tidak ditemukan di HP ini. Pilihan:\n\n" +
                "1. HP Huawei: pasang AppGallery / HMS Core resmi dari situs Huawei, lalu pasang " +
                "aplikasi dari AppGallery.\n" +
                "2. Toko alternatif yang tidak butuh GMS (mis. Aurora Store, dari situs resminya).\n" +
                "3. Unduh file APK dari sumber tepercaya, lalu gandakan dari berkas APK " +
                "(tambah aplikasi dari penyimpanan).\n\n" +
                "Google Play Services resmi tidak tersedia untuk HP Huawei baru. Aplikasi yang " +
                "bergantung pada layanan Google (login Google, notifikasi, Maps) mungkin tidak " +
                "berjalan penuh."
}
