package top.niunaijun.blackboxa.view.setting

import android.os.Bundle
import android.text.InputType
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.input.input
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.util.AppLock
import top.niunaijun.blackboxa.util.toast
import top.niunaijun.blackboxa.view.gms.GmsManagerActivity
import top.niunaijun.blackboxa.view.netinfo.IpInfoActivity

class SettingFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.setting, rootKey)

        initGms()
        initIpFinder()
        initAppLock()

        invalidHideState {
            val rootHidePreference: Preference = (findPreference("root_hide")!!)
            val hideRoot = AppManager.mBlackBoxLoader.hideRoot()
            rootHidePreference.setDefaultValue(hideRoot)
            rootHidePreference
        }

        invalidHideState {
            val daemonPreference: Preference = (findPreference("daemon_enable")!!)
            val mDaemonEnable = AppManager.mBlackBoxLoader.daemonEnable()
            daemonPreference.setDefaultValue(mDaemonEnable)
            daemonPreference
        }

        invalidHideState {
            val vpnPreference: Preference = (findPreference("use_vpn_network")!!)
            val mUseVpnNetwork = AppManager.mBlackBoxLoader.useVpnNetwork()
            vpnPreference.setDefaultValue(mUseVpnNetwork)
            vpnPreference
        }

        invalidHideState {
            val disableFlagSecurePreference: Preference = (findPreference("disable_flag_secure")!!)
            val mDisableFlagSecure = AppManager.mBlackBoxLoader.disableFlagSecure()
            disableFlagSecurePreference.setDefaultValue(mDisableFlagSecure)
            disableFlagSecurePreference
        }

        initSendLogs()
        initShareCrashLogs()
    }

    private fun initAppLock() {
        val pref: Preference = findPreference("app_lock") ?: return
        fun refresh() {
            pref.setSummary(
                    if (AppLock.isEnabled()) R.string.lock_summary_on else R.string.lock_summary_off
            )
        }
        refresh()
        pref.setOnPreferenceClickListener {
            if (AppLock.isEnabled()) {
                showManageLockDialog { refresh() }
            } else {
                showSetPinDialog { refresh() }
            }
            true
        }
    }

    private fun pinInput(
            titleRes: Int,
            hintRes: Int,
            hintArg: Int? = null,
            onOk: (String) -> Unit
    ) {
        val ctx = context ?: return
        MaterialDialog(ctx).show {
            title(titleRes)
            input(
                    hint = if (hintArg != null) getString(hintRes, hintArg) else getString(hintRes),
                    inputType =
                            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                    allowEmpty = false
            ) { _, text -> onOk(text.toString()) }
            positiveButton(R.string.done)
            negativeButton(R.string.cancel)
        }
    }

    private fun showSetPinDialog(onDone: () -> Unit) {
        pinInput(R.string.lock_setting_title, R.string.lock_new_pin, AppLock.MIN_PIN_LENGTH) { pin ->
            if (pin.length < AppLock.MIN_PIN_LENGTH) {
                toast(getString(R.string.lock_pin_short, AppLock.MIN_PIN_LENGTH))
                return@pinInput
            }
            pinInput(R.string.lock_setting_title, R.string.lock_confirm_pin) { again ->
                if (again == pin) {
                    AppLock.setPin(pin)
                    toast(R.string.lock_enabled_toast)
                    onDone()
                } else {
                    toast(R.string.lock_pin_mismatch)
                }
            }
        }
    }

    private fun showManageLockDialog(onDone: () -> Unit) {
        val ctx = context ?: return
        MaterialDialog(ctx).show {
            title(R.string.lock_setting_title)
            message(R.string.lock_summary_on)
            positiveButton(R.string.lock_change) {
                pinInput(R.string.lock_setting_title, R.string.lock_enter_current) { current ->
                    if (AppLock.verify(current)) {
                        showSetPinDialog(onDone)
                    } else {
                        toast(R.string.lock_wrong_pin)
                    }
                }
            }
            neutralButton(R.string.lock_turn_off) {
                pinInput(R.string.lock_setting_title, R.string.lock_enter_current) { current ->
                    if (AppLock.verify(current)) {
                        AppLock.clear()
                        toast(R.string.lock_disabled_toast)
                        onDone()
                    } else {
                        toast(R.string.lock_wrong_pin)
                    }
                }
            }
            negativeButton(R.string.cancel)
        }
    }

    private fun initIpFinder() {
        val ipFinderPreference: Preference = (findPreference("ip_finder")!!)
        ipFinderPreference.setOnPreferenceClickListener {
            IpInfoActivity.start(requireContext())
            true
        }
    }

    private fun initGms() {
        val gmsManagerPreference: Preference = (findPreference("gms_manager")!!)

        if (BlackBoxCore.get().isSupportGms) {

            gmsManagerPreference.setOnPreferenceClickListener {
                GmsManagerActivity.start(requireContext())
                true
            }
        } else {
            gmsManagerPreference.summary = getString(R.string.no_gms)
            gmsManagerPreference.isEnabled = false
        }
    }

    private fun invalidHideState(block: () -> Preference) {
        val pref = block()
        pref.setOnPreferenceChangeListener { preference, newValue ->
            val tmpHide = (newValue == true)
            when (preference.key) {
                "root_hide" -> {

                    AppManager.mBlackBoxLoader.invalidHideRoot(tmpHide)
                }
                "daemon_enable" -> {
                    AppManager.mBlackBoxLoader.invalidDaemonEnable(tmpHide)
                }
                "use_vpn_network" -> {
                    AppManager.mBlackBoxLoader.invalidUseVpnNetwork(tmpHide)
                }
                "disable_flag_secure" -> {
                    AppManager.mBlackBoxLoader.invalidDisableFlagSecure(tmpHide)
                }
            }

            toast(R.string.restart_module)
            return@setOnPreferenceChangeListener true
        }
    }
    /** Bagikan log crash terbaru (teks) lewat menu Bagikan, tanpa butuh jaringan/layanan khusus. */
    private fun initShareCrashLogs() {
        findPreference<Preference>("share_crash_logs")?.setOnPreferenceClickListener {
            try {
                val dir = java.io.File(requireContext().filesDir, "crash_logs")
                val files = dir.listFiles { f -> f.isFile }?.sortedByDescending { f -> f.lastModified() }
                        ?.take(5).orEmpty()
                if (files.isEmpty()) {
                    toast(R.string.share_crash_logs_none)
                } else {
                    val sb = StringBuilder()
                    sb.append("Perangkat: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}\n\n")
                    for (f in files) {
                        sb.append("===== ${f.name} =====\n")
                        sb.append(f.readText().take(12000)).append("\n\n")
                        if (sb.length > 60000) break
                    }
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                    send.type = "text/plain"
                    send.putExtra(android.content.Intent.EXTRA_TEXT, sb.toString().take(60000))
                    startActivity(android.content.Intent.createChooser(send, getString(R.string.share_crash_logs)))
                }
            } catch (e: Exception) {
                toast("Gagal membaca log: ${e.message}")
            }
            true
        }
    }

    private fun initSendLogs() {
        val sendLogsPreference: Preference? = findPreference("send_logs")
        sendLogsPreference?.setOnPreferenceClickListener {
            it.isEnabled = false
            BlackBoxCore.get()
                    .sendLogs(
                            "Manual Log Upload from Settings",
                            true,
                            object : BlackBoxCore.LogSendListener {
                                override fun onSuccess() {
                                    activity?.runOnUiThread { sendLogsPreference.isEnabled = true }
                                }

                                override fun onFailure(error: String?) {
                                    activity?.runOnUiThread { sendLogsPreference.isEnabled = true }
                                }
                            }
                    )
            toast("Sending logs... (Check notifications for status)")
            true
        }
    }
}
