package top.niunaijun.blackboxa.util

import android.os.SystemClock
import android.util.Base64
import android.util.Log
import java.security.MessageDigest
import java.security.SecureRandom
import top.niunaijun.blackboxa.app.AppManager

/**
 * Kunci aplikasi dengan PIN. PIN tidak disimpan langsung, hanya hash SHA-256 + salt acak.
 * Aplikasi terkunci lagi jika ditinggalkan lebih dari [TIMEOUT_MS] atau setelah proses dimulai ulang.
 */
object AppLock {
    private const val TAG = "AppLock"
    private const val KEY_HASH = "LockHash"
    private const val KEY_SALT = "LockSalt"
    private const val TIMEOUT_MS = 30_000L
    const val MIN_PIN_LENGTH = 4

    private var unlocked = false
    private var leftAt = 0L

    private val prefs
        get() = AppManager.mRemarkSharedPreferences

    fun isEnabled(): Boolean =
            try {
                !prefs.getString(KEY_HASH, null).isNullOrEmpty()
            } catch (e: Exception) {
                Log.e(TAG, "Error reading lock state: ${e.message}")
                false
            }

    fun setPin(pin: String) {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val salt = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        prefs.edit().putString(KEY_SALT, salt).putString(KEY_HASH, hash(salt, pin)).apply()
        markUnlocked()
    }

    fun verify(pin: String): Boolean =
            try {
                val salt = prefs.getString(KEY_SALT, null) ?: ""
                val saved = prefs.getString(KEY_HASH, null) ?: ""
                saved.isNotEmpty() && MessageDigest.isEqual(
                        saved.toByteArray(),
                        hash(salt, pin).toByteArray()
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error verifying PIN: ${e.message}")
                false
            }

    fun clear() {
        prefs.edit().remove(KEY_HASH).remove(KEY_SALT).apply()
        unlocked = false
        leftAt = 0L
    }

    /** True jika layar kunci harus ditampilkan sekarang. */
    fun needsUnlock(): Boolean {
        if (!isEnabled()) return false
        if (unlocked && leftAt != 0L && SystemClock.elapsedRealtime() - leftAt > TIMEOUT_MS) {
            unlocked = false
        }
        return !unlocked
    }

    fun markLeft() {
        leftAt = SystemClock.elapsedRealtime()
    }

    fun markUnlocked() {
        unlocked = true
        leftAt = 0L
    }

    private fun hash(salt: String, pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }
}
