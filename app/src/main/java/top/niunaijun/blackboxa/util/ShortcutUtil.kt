package top.niunaijun.blackboxa.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.input.input
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.App
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.bean.AppInfo
import top.niunaijun.blackboxa.util.ContextUtil.openAppSystemSettings
import top.niunaijun.blackboxa.view.main.ShortcutActivity


object ShortcutUtil {

    // Ukuran ikon pintasan. Bitmap sangat besar bisa membuat pembuatan pintasan gagal
    // (TransactionTooLargeException) di sebagian launcher.
    private const val ICON_SIZE = 192

    fun createShortcut(context: Context, userID: Int, info: AppInfo) {

        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            toast(R.string.cannot_create_shortcut)
            return
        }

        val labelName = if (info.hasCustomName) info.name else info.name + userID
        val intent = Intent(context, ShortcutActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .putExtra("pkg", info.packageName)
            .putExtra("userId", userID)

        MaterialDialog(context).show {
            title(res = R.string.app_shortcut)
            input(
                hintRes = R.string.shortcut_name,
                prefill = labelName
            ) { _, input ->

                // Label kosong membuat ShortcutInfoCompat.Builder melempar exception.
                val label = input.toString().trim().ifEmpty { labelName }

                try {
                    val icon = buildIcon(context, info)
                    val shortcutInfo: ShortcutInfoCompat =
                        ShortcutInfoCompat.Builder(context, "${info.packageName}_$userID")
                            .setIntent(intent)
                            .setShortLabel(label)
                            .setLongLabel(label)
                            .setIcon(icon)
                            .build()

                    val requested =
                        ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
                    if (requested) {
                        showAllowPermissionDialog(context)
                    } else {
                        toast(R.string.cannot_create_shortcut)
                    }
                } catch (t: Throwable) {
                    android.util.Log.e("ShortcutUtil", "Gagal membuat pintasan: ${t.message}", t)
                    toast(R.string.cannot_create_shortcut)
                }
            }
            positiveButton(R.string.done)
            negativeButton(R.string.cancel)
        }
    }

    private fun buildIcon(context: Context, info: AppInfo): IconCompat {
        val bitmap: Bitmap? = try {
            info.icon?.toBitmap(ICON_SIZE, ICON_SIZE)
        } catch (t: Throwable) {
            null
        }
        return if (bitmap != null) {
            IconCompat.createWithBitmap(bitmap)
        } else {
            IconCompat.createWithResource(context, R.mipmap.ic_launcher)
        }
    }

    private fun showAllowPermissionDialog(context: Context){
        if (!AppManager.mBlackBoxLoader.showShortcutPermissionDialog()){
            return
        }

        MaterialDialog(context).show {
            title(R.string.try_add_shortcut)
            message(R.string.add_shortcut_fail_msg)
            positiveButton(R.string.done)
            negativeButton(R.string.permission_setting){
                App.getContext().openAppSystemSettings()
            }

            neutralButton(R.string.no_reminders){
                AppManager.mBlackBoxLoader.invalidShortcutPermissionDialog(false)
            }
        }

    }
}
