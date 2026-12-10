package top.niunaijun.blackboxa.app

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import top.niunaijun.blackboxa.view.main.BlackBoxLoader


object AppManager {
    private const val TAG = "AppManager"

    @JvmStatic
    val mBlackBoxLoader by lazy {
        try {
            BlackBoxLoader()
        } catch (e: Exception) {
            Log.e(TAG, "Error creating BlackBoxLoader: ${e.message}")

            BlackBoxLoader() 
        }
    }

    @JvmStatic
    val mBlackBoxCore by lazy {
        try {
            mBlackBoxLoader.getBlackBoxCore()
        } catch (e: Exception) {
            Log.e(TAG, "Error getting BlackBoxCore: ${e.message}")
            throw e 
        }
    }

    @JvmStatic
    val mRemarkSharedPreferences: SharedPreferences by lazy {
        try {
            App.getContext().getSharedPreferences("UserRemark", Context.MODE_PRIVATE)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating SharedPreferences: ${e.message}")
            throw e 
        }
    }

    /** Nama kustom per salinan aplikasi (per ruang pengguna + paket). Null jika belum diatur. */
    @JvmStatic
    fun getCustomLabel(userId: Int, packageName: String): String? {
        return try {
            mRemarkSharedPreferences.getString("Label$userId:$packageName", null)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading custom label: ${e.message}")
            null
        }
    }

    /** Simpan nama kustom. Teks kosong/null menghapus nama kustom (kembali ke nama asli). */
    @JvmStatic
    fun setCustomLabel(userId: Int, packageName: String, label: String?) {
        try {
            val clean = label?.trim().orEmpty()
            mRemarkSharedPreferences.edit().apply {
                if (clean.isEmpty()) remove("Label$userId:$packageName")
                else putString("Label$userId:$packageName", clean)
                apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saving custom label: ${e.message}")
        }
    }

    fun doAttachBaseContext(context: Context) {
        try {
            mBlackBoxLoader.attachBaseContext(context)
            mBlackBoxLoader.addLifecycleCallback()
        } catch (e: Exception) {
            Log.e(TAG, "Error in doAttachBaseContext: ${e.message}")
            
        }
    }

    fun doOnCreate(context: Context) {
        try {
            mBlackBoxLoader.doOnCreate(context)
            initThirdService(context)
        } catch (e: Exception) {
            Log.e(TAG, "Error in doOnCreate: ${e.message}")
            
        }
    }

    private fun initThirdService(context: Context) {
        try {
            
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in initThirdService: ${e.message}")
        }
    }
}
