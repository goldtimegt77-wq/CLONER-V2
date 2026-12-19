package top.niunaijun.blackboxa.view.main

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.text.InputType
import top.niunaijun.blackbox.utils.Slog
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import androidx.appcompat.widget.SearchView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.viewpager2.widget.ViewPager2
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.callbacks.onDismiss
import com.afollestad.materialdialogs.input.input
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.App
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.databinding.ActivityMainBinding
import top.niunaijun.blackboxa.util.AppLock
import top.niunaijun.blackboxa.util.PlayStoreUtil
import top.niunaijun.blackboxa.util.Resolution
import top.niunaijun.blackboxa.util.toast
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.view.apps.AppsFragment
import top.niunaijun.blackboxa.view.base.LoadingActivity
import top.niunaijun.blackboxa.view.fake.FakeManagerActivity
import top.niunaijun.blackboxa.view.list.ListActivity
import top.niunaijun.blackboxa.view.setting.SettingActivity

class MainActivity : LoadingActivity() {

    private val viewBinding: ActivityMainBinding by inflate()

    private lateinit var mViewPagerAdapter: ViewPagerAdapter

    private val fragmentList = mutableListOf<AppsFragment>()

    private var currentUser = 0

    private var searchQuery = ""

    companion object {
        private const val TAG = "MainActivity"
        private const val STORAGE_PERMISSION_REQUEST_CODE = 1001
        private const val VPN_PERMISSION_REQUEST_CODE = 1002

        fun start(context: Context) {
            val intent = Intent(context, MainActivity::class.java)
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            super.onCreate(savedInstanceState)

            try {
                BlackBoxCore.get().onBeforeMainActivityOnCreate(this)
            } catch (e: Exception) {
                Log.e(TAG, "Error in onBeforeMainActivityOnCreate: ${e.message}")
            }

            setContentView(viewBinding.root)
            initToolbar(viewBinding.toolbarLayout.toolbar, R.string.app_name)
            initViewPager()
            initFab()
            initToolbarSubTitle()

            runStartupChecks()

            try {
                BlackBoxCore.get().onAfterMainActivityOnCreate(this)
            } catch (e: Exception) {
                Log.e(TAG, "Error in onAfterMainActivityOnCreate: ${e.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Critical error in onCreate: ${e.message}")
            
            showErrorDialog("Aplikasi gagal dimulai: ${e.message}")
        }
    }

    private fun runStartupChecks() {
        val firstRun = !AppManager.mRemarkSharedPreferences.getBoolean("HelpShown", false)
        if (firstRun) {
            AppManager.mRemarkSharedPreferences.edit { putBoolean("HelpShown", true) }
            showHelpDialog {
                checkStoragePermission()
                checkVpnPermission()
            }
        } else {
            checkStoragePermission()
            checkVpnPermission()
        }
    }

    private fun showHelpDialog(onClose: (() -> Unit)?) {
        try {
            MaterialDialog(this).show {
                title(res = R.string.help_title)
                message(res = R.string.help_message)
                positiveButton(res = R.string.help_ok)
                onDismiss { onClose?.invoke() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing help dialog: ${e.message}")
            onClose?.invoke()
        }
    }

    // ---- Kunci aplikasi (PIN) ----
    private var lockShowing = false

    override fun onStart() {
        super.onStart()
        checkAppLock()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.markLeft()
    }

    private fun checkAppLock() {
        try {
            if (!AppLock.needsUnlock()) {
                viewBinding.root.visibility = View.VISIBLE
                return
            }
            if (lockShowing) return
            lockShowing = true
            viewBinding.root.visibility = View.INVISIBLE
            MaterialDialog(this).show {
                title(res = R.string.lock_title)
                message(res = R.string.lock_message)
                input(
                        hintRes = R.string.lock_pin_hint,
                        inputType =
                                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                        allowEmpty = false
                ) { _, text ->
                    if (AppLock.verify(text.toString())) {
                        AppLock.markUnlocked()
                    } else {
                        toast(R.string.lock_wrong_pin)
                    }
                }
                positiveButton(res = R.string.done)
                negativeButton(res = R.string.lock_exit) { finishAffinity() }
                cancelable(false)
                onDismiss {
                    lockShowing = false
                    if (!isFinishing) {
                        viewBinding.root.post { checkAppLock() }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking app lock: ${e.message}")
            lockShowing = false
            viewBinding.root.visibility = View.VISIBLE
        }
    }

    private fun checkStoragePermission() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                
                if (!android.os.Environment.isExternalStorageManager()) {
                    Log.w(TAG, "MANAGE_EXTERNAL_STORAGE permission not granted")
                    showStoragePermissionDialog()
                }
            } else {
                
                if (androidx.core.content.ContextCompat.checkSelfPermission(
                                this,
                                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED ||
                                androidx.core.content.ContextCompat.checkSelfPermission(
                                        this,
                                        android.Manifest.permission.READ_EXTERNAL_STORAGE
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    Log.w(
                            TAG,
                            "Storage permissions not granted on Android ${android.os.Build.VERSION.SDK_INT}"
                    )
                    requestLegacyStoragePermission()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking storage permission: ${e.message}")
        }
    }

    private fun requestLegacyStoragePermission() {
        try {
            androidx.core.app.ActivityCompat.requestPermissions(
                    this,
                    arrayOf(
                            android.Manifest.permission.READ_EXTERNAL_STORAGE,
                            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ),
                    STORAGE_PERMISSION_REQUEST_CODE
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting storage permission: ${e.message}")
        }
    }

    override fun onRequestPermissionsResult(
            requestCode: Int,
            permissions: Array<out String>,
            grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STORAGE_PERMISSION_REQUEST_CODE) {
            if (grantResults.isNotEmpty() &&
                            grantResults.all {
                                it == android.content.pm.PackageManager.PERMISSION_GRANTED
                            }
            ) {
                Slog.d(TAG, "Storage permissions granted")
            } else {
                Log.w(TAG, "Storage permissions denied")
            }
        }
    }

    private fun showStoragePermissionDialog() {
        try {
            MaterialDialog(this).show {
                title(text = "Izin Penyimpanan Diperlukan")
                message(
                        text =
                                "Aplikasi ini membutuhkan izin 'Akses Semua File' agar aplikasi ganda berjalan dengan benar. Tanpa izin ini, sebagian aplikasi bisa error.\n\nSilakan berikan izin di layar berikutnya."
                )
                positiveButton(text = "Berikan Izin") { openAllFilesAccessSettings() }
                negativeButton(text = "Nanti") { Log.w(TAG, "User postponed storage permission") }
                cancelable(false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing storage permission dialog: ${e.message}")
        }
    }

    private fun openAllFilesAccessSettings() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val intent =
                        Intent(
                                android.provider.Settings
                                        .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                        )
                intent.data = Uri.parse("package:$packageName")
                storagePermissionResult.launch(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error opening storage settings: ${e.message}")
            
            try {
                val intent =
                        Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                storagePermissionResult.launch(intent)
            } catch (e2: Exception) {
                Log.e(TAG, "Error opening fallback storage settings: ${e2.message}")
            }
        }
    }

    private val storagePermissionResult =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        if (android.os.Environment.isExternalStorageManager()) {
                            Slog.d(TAG, "Storage permission granted!")
                        } else {
                            Log.w(TAG, "Storage permission still not granted")
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling storage permission result: ${e.message}")
                }
            }

    
    private fun checkVpnPermission() {
        try {
            // Izin VPN hanya diminta jika pengguna mengaktifkan "Gunakan Jaringan VPN" di Pengaturan
            if (!AppManager.mBlackBoxLoader.useVpnNetwork()) return
            val vpnIntent = VpnService.prepare(this)
            if (vpnIntent != null) {
                
                Slog.d(TAG, "VPN permission not granted, requesting...")
                vpnPermissionResult.launch(vpnIntent)
            } else {
                
                Slog.d(TAG, "VPN permission already granted")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking VPN permission: ${e.message}")
        }
    }

    private val vpnPermissionResult =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                try {
                    if (result.resultCode == RESULT_OK) {
                        Slog.d(TAG, "VPN permission granted!")
                        
                    } else {
                        Log.w(TAG, "VPN permission denied by user")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling VPN permission result: ${e.message}")
                }
            }

    private fun showErrorDialog(message: String) {
        try {
            MaterialDialog(this).show {
                title(text = "Terjadi Kesalahan")
                message(text = message)
                positiveButton(text = "OK") { finish() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing error dialog: ${e.message}")
            finish()
        }
    }

    private fun initToolbarSubTitle() {
        try {
            updateUserRemark(0)

            viewBinding.toolbarLayout.toolbar.getChildAt(1)?.setOnClickListener {
                showRenameSpaceDialog()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in initToolbarSubTitle: ${e.message}")
        }
    }

    private fun showRenameSpaceDialog() {
        try {
            MaterialDialog(this).show {
                title(res = R.string.space_rename_title)
                input(
                        hintRes = R.string.userRemark,
                        prefill = viewBinding.toolbarLayout.toolbar.subtitle,
                        allowEmpty = true
                ) { _, input ->
                    try {
                        val name = input.toString().trim()
                        AppManager.mRemarkSharedPreferences.edit {
                            putString("Remark$currentUser", name)
                        }
                        updateUserRemark(currentUser)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error saving user remark: ${e.message}")
                    }
                }
                positiveButton(res = R.string.done)
                negativeButton(res = R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing remark dialog: ${e.message}")
        }
    }

    private fun defaultSpaceName(userId: Int): String = getString(R.string.space_default, userId + 1)

    private fun initViewPager() {
        try {
            val userList = BlackBoxCore.get().users
            userList.forEach { fragmentList.add(AppsFragment.newInstance(it.id)) }

            currentUser = userList.firstOrNull()?.id ?: 0
            fragmentList.add(AppsFragment.newInstance(userList.size))

            mViewPagerAdapter = ViewPagerAdapter(this)
            mViewPagerAdapter.replaceData(fragmentList)
            viewBinding.viewPager.adapter = mViewPagerAdapter
            viewBinding.dotsIndicator.setViewPager2(viewBinding.viewPager)
            viewBinding.viewPager.registerOnPageChangeCallback(
                    object : ViewPager2.OnPageChangeCallback() {
                        override fun onPageSelected(position: Int) {
                            try {
                                super.onPageSelected(position)
                                currentUser = fragmentList[position].userID
                                fragmentList[position].filter(searchQuery)
                                updateUserRemark(currentUser)
                                showFloatButton(true)
                            } catch (e: Exception) {
                                Log.e(TAG, "Error in onPageSelected: ${e.message}")
                            }
                        }
                    }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error in initViewPager: ${e.message}")
        }
    }

    private fun initFab() {
        try {
            viewBinding.fab.setOnClickListener {
                try {
                    val userId = viewBinding.viewPager.currentItem
                    val intent = Intent(this, ListActivity::class.java)
                    intent.putExtra("userID", userId)
                    apkPathResult.launch(intent)
                } catch (e: Exception) {
                    Log.e(TAG, "Error launching ListActivity: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in initFab: ${e.message}")
        }
    }

    fun showFloatButton(show: Boolean) {
        try {
            val tranY: Float = Resolution.convertDpToPixel(120F, App.getContext())
            val time = 200L
            if (show) {
                viewBinding.fab.animate().translationY(0f).alpha(1f).setDuration(time).start()
            } else {
                viewBinding.fab.animate().translationY(tranY).alpha(0f).setDuration(time).start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in showFloatButton: ${e.message}")
        }
    }

    fun scanUser() {
        try {
            val userList = BlackBoxCore.get().users

            if (fragmentList.size == userList.size) {
                fragmentList.add(AppsFragment.newInstance(fragmentList.size))
            } else if (fragmentList.size > userList.size + 1) {
                fragmentList.removeAt(fragmentList.lastIndex)
            }

            mViewPagerAdapter.notifyDataSetChanged()
        } catch (e: Exception) {
            Log.e(TAG, "Error in scanUser: ${e.message}")
        }
    }

    private fun updateUserRemark(userId: Int) {
        try {
            var remark =
                    AppManager.mRemarkSharedPreferences.getString("Remark$userId", null)
            if (remark.isNullOrBlank()) {
                remark = defaultSpaceName(userId)
            }

            viewBinding.toolbarLayout.toolbar.subtitle = remark
        } catch (e: Exception) {
            Log.e(TAG, "Error updating user remark: ${e.message}")
            viewBinding.toolbarLayout.toolbar.subtitle = defaultSpaceName(userId)
        }
    }

    private val apkPathResult =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                try {
                    if (it.resultCode == RESULT_OK) {
                        it.data?.let { data ->
                            val userId = data.getIntExtra("userID", 0)
                            val source = data.getStringExtra("source")
                            if (source != null) {
                                fragmentList[userId].installApk(source)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling APK path result: ${e.message}")
                }
            }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        try {
            menuInflater.inflate(R.menu.menu_main, menu)
            initSearchMenu(menu)
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Error creating options menu: ${e.message}")
            return false
        }
    }

    private fun initSearchMenu(menu: Menu?) {
        try {
            val searchItem = menu?.findItem(R.id.main_search) ?: return
            val searchView = searchItem.actionView as? SearchView ?: return
            searchView.queryHint = getString(R.string.search_hint)
            searchView.maxWidth = Int.MAX_VALUE
            searchView.findViewById<EditText>(androidx.appcompat.R.id.search_src_text)?.apply {
                setTextColor(Color.WHITE)
                setHintTextColor(Color.argb(160, 255, 255, 255))
            }
            searchView.setOnQueryTextListener(
                    object : SearchView.OnQueryTextListener {
                        override fun onQueryTextSubmit(query: String?): Boolean = true

                        override fun onQueryTextChange(newText: String?): Boolean {
                            applySearch(newText)
                            return true
                        }
                    }
            )
            searchItem.setOnActionExpandListener(
                    object : MenuItem.OnActionExpandListener {
                        override fun onMenuItemActionExpand(item: MenuItem): Boolean = true

                        override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                            applySearch("")
                            return true
                        }
                    }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing search menu: ${e.message}")
        }
    }

    private fun applySearch(query: String?) {
        searchQuery = query?.trim().orEmpty()
        fragmentList.forEach { it.filter(searchQuery) }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        try {
            when (item.itemId) {
                R.id.main_playstore -> {
                    PlayStoreUtil.showDialog(this)
                }
                R.id.main_help -> {
                    showHelpDialog(null)
                }
                R.id.main_rename_space -> {
                    showRenameSpaceDialog()
                }
                R.id.main_setting -> {
                    SettingActivity.start(this)
                }
                R.id.main_room_identity -> {
                    fragmentList.getOrNull(viewBinding.viewPager.currentItem)?.showRoomIdentity()
                }
                R.id.main_local_net -> {
                    fragmentList.getOrNull(viewBinding.viewPager.currentItem)?.showLocalNet()
                }
                R.id.main_change_ip -> {
                    fragmentList.getOrNull(viewBinding.viewPager.currentItem)?.showChangeIp()
                }
                R.id.main_proxy_pool -> {
                    fragmentList.getOrNull(viewBinding.viewPager.currentItem)?.showProxyPool()
                }
                R.id.main_space_proxy -> {
                    fragmentList.getOrNull(viewBinding.viewPager.currentItem)?.showSpaceProxy()
                }
                R.id.main_hidden_apps -> {
                    fragmentList.getOrNull(viewBinding.viewPager.currentItem)?.showHiddenManager()
                }
                R.id.fake_location -> {
                    
                    val intent = Intent(this, FakeManagerActivity::class.java)
                    intent.putExtra("userID", currentUser)
                    startActivity(intent)
                }
            }

            return true
        } catch (e: Exception) {
            Log.e(TAG, "Error handling menu item selection: ${e.message}")
            return false
        }
    }
}
