package top.niunaijun.blackboxa.view.netinfo

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivityIpInfoBinding
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.view.base.BaseActivity
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.Collections

/**
 * Alat informasi jaringan sederhana: menampilkan IP publik (internet), IP lokal, dan jenis
 * jaringan yang sedang dipakai HP SAAT INI. Berlaku sama untuk semua ruang (satu HP memang
 * hanya punya satu koneksi internet), sekadar informasi, dan tidak mengubah apa pun.
 */
class IpInfoActivity : BaseActivity() {

    private val viewBinding: ActivityIpInfoBinding by inflate()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)
        try {
            initToolbar(viewBinding.toolbar, R.string.ip_finder_title, showBack = true)
            viewBinding.refreshButton.setOnClickListener { refreshAll() }
            refreshAll()
        } catch (e: Exception) {
            Log.e(TAG, "Error on create: ${e.message}")
        }
    }

    private fun refreshAll() {
        try {
            viewBinding.localIpValue.text = getLocalIpAddress() ?: getString(R.string.ip_finder_unknown)
            viewBinding.networkTypeValue.text = getNetworkTypeLabel()
            fetchPublicIp()
        } catch (e: Exception) {
            Log.e(TAG, "Error refreshing network info: ${e.message}")
        }
    }

    private fun getLocalIpAddress(): String? {
        return try {
            for (intf in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (addr in Collections.list(intf.inetAddresses)) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (e: Exception) {
            Log.e(TAG, "Error getting local IP: ${e.message}")
            null
        }
    }

    private fun getNetworkTypeLabel(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return getString(R.string.ip_finder_no_network)
            val caps = cm.getNetworkCapabilities(network) ?: return getString(R.string.ip_finder_no_network)
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> getString(R.string.ip_finder_wifi)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> getString(R.string.ip_finder_cellular)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> getString(R.string.ip_finder_ethernet)
                else -> getString(R.string.ip_finder_other)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting network type: ${e.message}")
            getString(R.string.ip_finder_unknown)
        }
    }

    private fun fetchPublicIp() {
        viewBinding.publicIpValue.text = getString(R.string.ip_finder_loading)
        lifecycleScope.launch {
            val ip = withContext(Dispatchers.IO) {
                try {
                    val conn = URL("https://api.ipify.org").openConnection() as HttpURLConnection
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    val result = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText().trim() }
                    conn.disconnect()
                    result
                } catch (e: Exception) {
                    Log.e(TAG, "Error fetching public IP: ${e.message}")
                    null
                }
            }
            try {
                viewBinding.publicIpValue.text = ip ?: getString(R.string.ip_finder_fail)
            } catch (e: Exception) {
                Log.e(TAG, "Error showing public IP: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "IpInfoActivity"

        fun start(context: Context) {
            context.startActivity(Intent(context, IpInfoActivity::class.java))
        }
    }
}
