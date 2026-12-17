package top.niunaijun.blackboxa.view.apps

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AlertDialog
import android.text.InputType
import android.os.Build
import android.graphics.Point
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import cbfg.rvadapter.RVAdapter
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.input.input
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.utils.VirtualDeviceId
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.bean.AppInfo
import top.niunaijun.blackboxa.databinding.FragmentAppsBinding
import top.niunaijun.blackboxa.util.InjectionUtil
import top.niunaijun.blackboxa.util.ShortcutUtil
import top.niunaijun.blackboxa.app.App
import top.niunaijun.blackboxa.biz.cache.AppSharedPreferenceDelegate
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.util.MemoryManager
import top.niunaijun.blackboxa.util.toast
import top.niunaijun.blackboxa.view.base.LoadingActivity
import top.niunaijun.blackboxa.view.main.MainActivity
import java.util.*
import kotlin.math.abs



class AppsFragment : Fragment() {

    var userID: Int = 0

    private lateinit var viewModel: AppsViewModel

    private lateinit var mAdapter: RVAdapter<AppInfo>

    // Instance AppsAdapter sesungguhnya (factory di dalam mAdapter), dipakai untuk
    // menyimpan status mode "Buka Bersama" khusus ruang ini. mAdapter sendiri bertipe
    // RVAdapter<AppInfo> (pembungkus dari library), jadi tidak punya properti ini.
    private lateinit var appsAdapter: AppsAdapter

    // Info batasan "Buka Bersama" cukup ditampilkan sekali saja, tidak di setiap pemakaian.
    private var mShowMultiLaunchInfo by AppSharedPreferenceDelegate(App.getContext(), true)

    private val viewBinding: FragmentAppsBinding by inflate()

    private var popupMenu: PopupMenu? = null

    // Daftar lengkap (belum difilter) dan kata kunci pencarian saat ini
    private var allApps: List<AppInfo> = emptyList()
    private var searchQuery: String = ""
    private var touchCallBack: AppsTouchCallBack? = null

    companion object {
        private const val TAG = "AppsFragment"
        
        fun newInstance(userID:Int): AppsFragment {
            val fragment = AppsFragment()
            val bundle = bundleOf("userID" to userID)
            fragment.arguments = bundle
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            super.onCreate(savedInstanceState)
            viewModel =
                ViewModelProvider(this, InjectionUtil.getAppsFactory()).get(AppsViewModel::class.java)
            userID = requireArguments().getInt("userID", 0)
        } catch (e: Exception) {
            Log.e(TAG, "Error in onCreate: ${e.message}")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        try {
            viewBinding.stateView.showEmpty()

            appsAdapter = AppsAdapter()
            mAdapter =
                RVAdapter<AppInfo>(requireContext(), appsAdapter).bind(viewBinding.recyclerView)

            viewBinding.recyclerView.adapter = mAdapter
            
            
            val layoutManager = GridLayoutManager(requireContext(), 4)
            layoutManager.isItemPrefetchEnabled = true
            layoutManager.initialPrefetchItemCount = 8
            viewBinding.recyclerView.layoutManager = layoutManager
            
            
            viewBinding.recyclerView.setItemViewCacheSize(20)
            viewBinding.recyclerView.setHasFixedSize(true)
            
            
            viewBinding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    try {
                        super.onScrollStateChanged(recyclerView, newState)
                        when (newState) {
                            RecyclerView.SCROLL_STATE_IDLE -> {
                                
                                MemoryManager.optimizeMemoryForRecyclerView()
                            }
                            RecyclerView.SCROLL_STATE_DRAGGING -> {
                                
                                
                            }
                            RecyclerView.SCROLL_STATE_SETTLING -> {
                                
                                
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error in scroll state change: ${e.message}")
                    }
                }
                
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    try {
                        super.onScrolled(recyclerView, dx, dy)
                        
                        if (Math.abs(dy) > 100) {
                            
                            
                            
                            if (MemoryManager.isMemoryCritical()) {
                                Log.w(TAG, "Memory critical during fast scrolling, forcing GC")
                                MemoryManager.forceGarbageCollectionIfNeeded()
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error in scroll: ${e.message}")
                    }
                }
            })

            val touchCallBack = AppsTouchCallBack { from, to ->
                try {
                    onItemMove(from, to)
                    viewModel.updateSortLiveData.postValue(true)
                } catch (e: Exception) {
                    Log.e(TAG, "Error in touch callback: ${e.message}")
                }
            }

            touchCallBack.dragEnabled = searchQuery.isBlank()
            this.touchCallBack = touchCallBack
            val itemTouchHelper = ItemTouchHelper(touchCallBack)
            itemTouchHelper.attachToRecyclerView(viewBinding.recyclerView)

            mAdapter.setItemClickListener { _, data, position ->
                try {
                    if (appsAdapter.selectionMode) {
                        toggleSelection(data.packageName, position)
                    } else {
                        showLoading()
                        viewModel.launchApk(data.packageName, userID)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error launching app: ${e.message}")
                    hideLoading()
                }
            }

            interceptTouch()
            setOnLongClick()
            return viewBinding.root
        } catch (e: Exception) {
            Log.e(TAG, "Error in onCreateView: ${e.message}")
            
            return View(requireContext())
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        try {
            super.onViewCreated(view, savedInstanceState)
            initData()
        } catch (e: Exception) {
            Log.e(TAG, "Error in onViewCreated: ${e.message}")
        }
    }

    override fun onStart() {
        try {
            super.onStart()
            
            
            try {
                BlackBoxCore.get().addServiceAvailableCallback {
                    Log.d(TAG, "Services became available, refreshing app list")
                    
                    viewModel.getInstalledAppsWithRetry(userID)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error registering service available callback: ${e.message}")
            }
            
            viewModel.getInstalledAppsWithRetry(userID)
        } catch (e: Exception) {
            Log.e(TAG, "Error in onStart: ${e.message}")
        }
    }

    
    private fun interceptTouch() {
        try {
            val point = Point()
            var isScrolling = false
            var scrollStartTime = 0L
            
            viewBinding.recyclerView.setOnTouchListener { _, e ->
                try {
                    when (e.action) {
                        MotionEvent.ACTION_DOWN -> {
                            
                            isScrolling = false
                            scrollStartTime = System.currentTimeMillis()
                            point.set(0, 0)
                        }
                        
                        MotionEvent.ACTION_UP -> {
                            val scrollDuration = System.currentTimeMillis() - scrollStartTime
                            
                            
                            if (!isScrolling && !isMove(point, e) && scrollDuration < 500) {
                                try {
                                    popupMenu?.show()
                                } catch (e: Exception) {
                                    Log.e(TAG, "Error showing popup menu: ${e.message}")
                                }
                            }
                            
                            popupMenu = null
                            point.set(0, 0)
                            isScrolling = false
                        }

                        MotionEvent.ACTION_MOVE -> {
                            if (point.x == 0 && point.y == 0) {
                                point.x = e.rawX.toInt()
                                point.y = e.rawY.toInt()
                            }
                            
                            
                            if (isMove(point, e)) {
                                isScrolling = true
                                popupMenu?.dismiss()
                            }
                            
                            
                            isDownAndUp(point, e)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error in touch listener: ${e.message}")
                }
                return@setOnTouchListener false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in interceptTouch: ${e.message}")
        }
    }

    private fun isMove(point: Point, e: MotionEvent): Boolean {
        return try {
            val max = 40

            val x = point.x
            val y = point.y

            val xU = abs(x - e.rawX)
            val yU = abs(y - e.rawY)
            xU > max || yU > max
        } catch (e: Exception) {
            Log.e(TAG, "Error in isMove: ${e.message}")
            false
        }
    }

    private fun isDownAndUp(point: Point, e: MotionEvent) {
        try {
            val min = 10
            val y = point.y
            val yU = y - e.rawY

            if (abs(yU) > min) {
                try {
                    (requireActivity() as? MainActivity)?.showFloatButton(yU < 0)
                } catch (e: Exception) {
                    Log.e(TAG, "Error showing/hiding float button: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in isDownAndUp: ${e.message}")
        }
    }

    private fun onItemMove(fromPosition: Int, toPosition: Int) {
        try {
            
            val items = mAdapter.getItems()
            if (fromPosition < 0 || toPosition < 0 || 
                fromPosition >= items.size || toPosition >= items.size) {
                Log.w(TAG, "Invalid positions for move: from=$fromPosition, to=$toPosition, size=${items.size}")
                return
            }
            
            if (fromPosition < toPosition) {
                for (i in fromPosition until toPosition) {
                    try {
                        Collections.swap(items, i, i + 1)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error swapping items at position $i: ${e.message}")
                        return
                    }
                }
            } else {
                for (i in fromPosition downTo toPosition + 1) {
                    try {
                        Collections.swap(items, i, i - 1)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error swapping items at position $i: ${e.message}")
                        return
                    }
                }
            }
            
            try {
                mAdapter.notifyItemMoved(fromPosition, toPosition)
            } catch (e: Exception) {
                Log.e(TAG, "Error notifying item moved: ${e.message}")
                
                mAdapter.notifyDataSetChanged()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in onItemMove: ${e.message}")
        }
    }

    /** Masuk ke mode pilih untuk fitur "Buka Bersama", dengan [firstPackage] langsung dicentang. */
    private fun enterSelectionMode(firstPackage: String) {
        try {
            appsAdapter.selectionMode = true
            appsAdapter.selectedPackages.clear()
            appsAdapter.selectedPackages.add(firstPackage)
            touchCallBack?.dragEnabled = false
            mAdapter.notifyDataSetChanged()
            updateMultiLaunchBar()
            if (mShowMultiLaunchInfo) {
                mShowMultiLaunchInfo = false
                MaterialDialog(requireContext()).show {
                    title(R.string.app_multi_select)
                    message(R.string.multi_launch_info)
                    positiveButton(R.string.done)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error entering selection mode: ${e.message}")
        }
    }

    private fun exitSelectionMode() {
        try {
            appsAdapter.selectionMode = false
            appsAdapter.selectedPackages.clear()
            touchCallBack?.dragEnabled = searchQuery.isBlank()
            if (this::mAdapter.isInitialized) mAdapter.notifyDataSetChanged()
            viewBinding.multiLaunchBar.visibility = View.GONE
        } catch (e: Exception) {
            Log.e(TAG, "Error exiting selection mode: ${e.message}")
        }
    }

    private fun toggleSelection(packageName: String, position: Int) {
        try {
            if (appsAdapter.selectedPackages.contains(packageName)) {
                appsAdapter.selectedPackages.remove(packageName)
            } else {
                appsAdapter.selectedPackages.add(packageName)
            }
            mAdapter.notifyItemChanged(position)
            updateMultiLaunchBar()
        } catch (e: Exception) {
            Log.e(TAG, "Error toggling selection: ${e.message}")
        }
    }

    private fun updateMultiLaunchBar() {
        try {
            val count = appsAdapter.selectedPackages.size
            viewBinding.multiLaunchBar.visibility = if (count > 0) View.VISIBLE else View.GONE
            viewBinding.multiLaunchCount.text = getString(R.string.multi_launch_count, count)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating multi launch bar: ${e.message}")
        }
    }

    private fun launchSelectedTogether() {
        try {
            val selected = appsAdapter.selectedPackages.toList()
            if (selected.isEmpty()) {
                toast(R.string.multi_launch_empty)
                return
            }
            showLoading()
            toast(getString(R.string.multi_launch_opening, selected.size))
            viewModel.launchTogether(selected, userID)
        } catch (e: Exception) {
            Log.e(TAG, "Error launching selected apps together: ${e.message}")
            hideLoading()
        }
    }

    /** "Samakan Info Perangkat untuk Semua Aplikasi": konfirmasi dulu, lalu terapkan ke seluruh ruang. */
    private fun confirmApplyDeviceInfoToAll() {
        try {
            val packages = allApps.map { it.packageName }
            if (packages.isEmpty()) {
                toast(R.string.device_info_all_empty)
                return
            }
            MaterialDialog(requireContext()).show {
                title(R.string.device_info_all_menu)
                message(text = getString(R.string.device_info_all_confirm, packages.size))
                positiveButton(R.string.done) { applyDeviceInfoToAll(packages) }
                negativeButton(R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error confirming device info for all apps: ${e.message}")
        }
    }

    private fun applyDeviceInfoToAll(packages: List<String>) {
        try {
            for (pkg in packages) {
                BlackBoxCore.get().stopPackage(pkg, userID)
            }
            VirtualDeviceId.applyRoomIdentity(userID, packages)
            toast(getString(R.string.device_info_all_done, packages.size))
        } catch (e: Exception) {
            Log.e(TAG, "Error applying device info to all apps: ${e.message}")
        }
    }

    private fun setOnLongClick() {
        try {
            mAdapter.setItemLongClickListener { view, data, position ->
                try {
                    if (appsAdapter.selectionMode) {
                        toggleSelection(data.packageName, position)
                        return@setItemLongClickListener
                    }
                    popupMenu = PopupMenu(requireContext(),view).also {
                        it.inflate(R.menu.app_menu)
                        it.setOnMenuItemClickListener { item ->
                            try {
                                when (item.itemId) {
                                    R.id.app_remove -> {
                                        if (data.isXpModule) {
                                            toast(R.string.uninstall_module_toast)
                                        } else {
                                            unInstallApk(data)
                                        }
                                    }

                                    R.id.app_clear -> {
                                        clearApk(data)
                                    }

                                    R.id.app_stop -> {
                                        stopApk(data)
                                    }

                                    R.id.app_rename -> {
                                        renameApp(data)
                                    }

                                    R.id.app_shortcut -> {
                                        ShortcutUtil.createShortcut(requireContext(), userID, data)
                                    }

                                    R.id.app_device_info -> {
                                        showDeviceInfo(data)
                                    }

                                    R.id.app_multi_select -> {
                                        enterSelectionMode(data.packageName)
                                    }

                                    R.id.app_device_info_all -> {
                                        confirmApplyDeviceInfoToAll()
                                    }
                                }
                                return@setOnMenuItemClickListener true
                            } catch (e: Exception) {
                                Log.e(TAG, "Error in menu item click: ${e.message}")
                                return@setOnMenuItemClickListener false
                            }
                        }
                        it.show()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error in long click: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in setOnLongClick: ${e.message}")
        }
    }
    
    private fun initData() {
        try {
            viewBinding.stateView.showLoading()
            viewModel.getInstalledApps(userID)

            viewBinding.multiLaunchCancel.setOnClickListener { exitSelectionMode() }
            viewBinding.multiLaunchGo.setOnClickListener { launchSelectedTogether() }

            viewModel.multiLaunchLiveData.observe(viewLifecycleOwner) { result ->
                try {
                    hideLoading()
                    val (success, total) = result
                    exitSelectionMode()
                    if (total > 0) {
                        toast(getString(R.string.multi_launch_count, success) + " / $total")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error observing multi launch result: ${e.message}")
                }
            }
            viewModel.appsLiveData.observe(viewLifecycleOwner) {
                try {
                    if (it != null) {
                        allApps = it
                        applyFilter()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error observing apps data: ${e.message}")
                }
            }

            viewModel.resultLiveData.observe(viewLifecycleOwner) {
                try {
                    if (!TextUtils.isEmpty(it)) {
                        hideLoading()
                        requireContext().toast(it)
                        viewModel.getInstalledApps(userID)
                        scanUser()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error observing result data: ${e.message}")
                }
            }

            viewModel.launchLiveData.observe(viewLifecycleOwner) {
                try {
                    it?.run {
                        hideLoading()
                        if (!it) {
                            toast(R.string.start_fail)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error observing launch data: ${e.message}")
                }
            }

            viewModel.updateSortLiveData.observe(viewLifecycleOwner) {
                try {
                    // Saat pencarian aktif daftar yang tampil hanya sebagian, jangan simpan urutannya
                    if (this::mAdapter.isInitialized && searchQuery.isBlank()) {
                        viewModel.updateApkOrder(userID, mAdapter.getItems())
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error observing sort data: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in initData: ${e.message}")
        }
    }

    /** Dipanggil MainActivity saat kata kunci pencarian berubah. */
    fun filter(query: String?) {
        searchQuery = query?.trim().orEmpty()
        touchCallBack?.dragEnabled = searchQuery.isBlank()
        if (this::mAdapter.isInitialized) {
            applyFilter()
        }
    }

    private fun applyFilter() {
        try {
            val q = searchQuery
            val shown =
                    if (q.isEmpty()) {
                        allApps
                    } else {
                        allApps.filter {
                            it.name.contains(q, ignoreCase = true) ||
                                    it.packageName.contains(q, ignoreCase = true)
                        }
                    }
            mAdapter.setItems(shown)
            if (allApps.isEmpty()) {
                viewBinding.stateView.showEmpty()
            } else {
                viewBinding.stateView.showContent()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error applying filter: ${e.message}")
        }
    }

    private fun renameApp(info: AppInfo) {
        try {
            MaterialDialog(requireContext()).show {
                title(R.string.app_rename)
                message(R.string.app_rename_message)
                input(
                        hintRes = R.string.app_rename_hint,
                        prefill = info.name,
                        allowEmpty = true
                ) { _, text ->
                    try {
                        AppManager.setCustomLabel(userID, info.packageName, text.toString())
                        viewModel.getInstalledApps(userID)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error renaming app: ${e.message}")
                    }
                }
                positiveButton(R.string.done)
                negativeButton(R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing rename dialog: ${e.message}")
        }
    }

    override fun onStop() {
        try {
            super.onStop()
            viewModel.resultLiveData.value = null
            viewModel.launchLiveData.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Error in onStop: ${e.message}")
        }
    }

    private fun unInstallApk(info: AppInfo) {
        try {
            MaterialDialog(requireContext()).show {
                title(R.string.uninstall_app)
                message(text = getString(R.string.uninstall_app_hint, info.name))
                positiveButton(R.string.done) {
                    try {
                        showLoading()
                        viewModel.unInstall(info.packageName, userID)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error uninstalling app: ${e.message}")
                        hideLoading()
                    }
                }
                negativeButton(R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing uninstall dialog: ${e.message}")
        }
    }

    
    private fun showDeviceInfo(info: AppInfo) {
        try {
            val ids = VirtualDeviceId.infoFor(userID, info.packageName)
            val idText =
                    getString(
                            R.string.device_info_ids,
                            ids.imei1,
                            ids.imei2,
                            ids.meid,
                            ids.imsi,
                            ids.serial,
                            ids.androidId
                    )
            val buildText =
                    if (ids.model.isNullOrEmpty()) {
                        getString(R.string.device_build_original)
                    } else {
                        "${ids.brand ?: Build.BRAND} ${ids.model}"
                    }
            val statusText =
                    getString(
                            R.string.device_info_status,
                            getString(
                                    if (ids.enabled) R.string.device_state_on
                                    else R.string.device_state_off
                            ),
                            buildText
                    )
            MaterialDialog(requireContext()).show {
                title(text = getString(R.string.device_info_title, info.name))
                message(text = "$idText\n\n$statusText\n\n${getString(R.string.device_info_note)}")
                positiveButton(R.string.device_info_copy) {
                    try {
                        val cm =
                                requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as
                                        ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(info.name, idText))
                        toast(R.string.device_info_copied)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error copying device info: ${e.message}")
                    }
                }
                neutralButton(R.string.device_info_edit) { showDeviceEditMenu(info, ids) }
                negativeButton(R.string.device_info_close)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing device info: ${e.message}")
        }
    }

    private fun showDeviceEditMenu(info: AppInfo, ids: VirtualDeviceId.Info) {
        try {
            val labels =
                    arrayOf(
                            getString(R.string.device_edit_imei),
                            getString(R.string.device_edit_random),
                            getString(R.string.device_edit_build),
                            getString(R.string.device_edit_build_reset),
                            getString(
                                    if (ids.enabled) R.string.device_edit_toggle_off
                                    else R.string.device_edit_toggle_on
                            )
                    )
            AlertDialog.Builder(requireContext())
                    .setTitle(R.string.device_edit_title)
                    .setItems(labels) { _, which ->
                        try {
                            when (which) {
                                0 -> editImei(info, ids)
                                1 -> confirmRegenerateDeviceInfo(info)
                                2 -> editBuild(info, ids)
                                3 -> applyDeviceChange(info) {
                                    VirtualDeviceId.setBuild(userID, info.packageName, null, null)
                                }
                                4 -> applyDeviceChange(info) {
                                    VirtualDeviceId.setEnabled(userID, info.packageName, !ids.enabled)
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error in device edit menu: ${e.message}")
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
        } catch (e: Exception) {
            Log.e(TAG, "Error showing device edit menu: ${e.message}")
        }
    }

    /** Hentikan aplikasi, jalankan perubahan, lalu beri tahu pengguna. */
    private fun applyDeviceChange(info: AppInfo, change: () -> Unit) {
        try {
            BlackBoxCore.get().stopPackage(info.packageName, userID)
            change()
            toast(R.string.device_saved)
        } catch (e: Exception) {
            Log.e(TAG, "Error applying device change: ${e.message}")
        }
    }

    private fun askText(
            titleRes: Int,
            hintRes: Int,
            prefill: String,
            numeric: Boolean,
            maxLength: Int?,
            onOk: (String) -> Unit
    ) {
        MaterialDialog(requireContext()).show {
            title(titleRes)
            message(hintRes)
            input(
                    prefill = prefill,
                    inputType =
                            if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT,
                    maxLength = maxLength,
                    allowEmpty = false
            ) { _, text -> onOk(text.toString().trim()) }
            positiveButton(R.string.done)
            negativeButton(R.string.cancel)
        }
    }

    private fun editImei(info: AppInfo, ids: VirtualDeviceId.Info) {
        askText(R.string.device_imei1_title, R.string.device_imei_hint, ids.imei1, true, 15) { imei1 ->
            if (!VirtualDeviceId.isValidImei(imei1)) {
                toast(R.string.device_imei_invalid)
                return@askText
            }
            askText(R.string.device_imei2_title, R.string.device_imei_hint, ids.imei2, true, 15) { imei2 ->
                if (!VirtualDeviceId.isValidImei(imei2)) {
                    toast(R.string.device_imei_invalid)
                    return@askText
                }
                applyDeviceChange(info) {
                    VirtualDeviceId.setImei(userID, info.packageName, imei1, imei2)
                }
            }
        }
    }

    private fun editBuild(info: AppInfo, ids: VirtualDeviceId.Info) {
        askText(R.string.device_model_title, R.string.device_build_hint, ids.model ?: Build.MODEL, false, null) { model ->
            askText(R.string.device_brand_title, R.string.device_build_hint, ids.brand ?: Build.BRAND, false, null) { brand ->
                applyDeviceChange(info) {
                    VirtualDeviceId.setBuild(userID, info.packageName, model, brand)
                }
            }
        }
    }

    private fun confirmRegenerateDeviceInfo(info: AppInfo) {
        try {
            MaterialDialog(requireContext()).show {
                title(R.string.device_edit_random)
                message(text = getString(R.string.device_info_regen_confirm, info.name))
                positiveButton(R.string.done) {
                    applyDeviceChange(info) {
                        VirtualDeviceId.regenerate(userID, info.packageName)
                    }
                }
                negativeButton(R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing regenerate dialog: ${e.message}")
        }
    }

    private fun stopApk(info: AppInfo) {
        try {
            MaterialDialog(requireContext()).show {
                title(R.string.app_stop)
                message(text = getString(R.string.app_stop_hint,info.name))
                positiveButton(R.string.done) {
                    try {
                        BlackBoxCore.get().stopPackage(info.packageName, userID)
                        toast(getString(R.string.is_stop,info.name))
                    } catch (e: Exception) {
                        Log.e(TAG, "Error stopping app: ${e.message}")
                    }
                }
                negativeButton(R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing stop dialog: ${e.message}")
        }
    }

    
    private fun clearApk(info: AppInfo) {
        try {
            MaterialDialog(requireContext()).show {
                title(R.string.app_clear)
                message(text = getString(R.string.app_clear_hint,info.name))
                positiveButton(R.string.done) {
                    try {
                        showLoading()
                        viewModel.clearApkData(info.packageName, userID)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error clearing app data: ${e.message}")
                        hideLoading()
                    }
                }
                negativeButton(R.string.cancel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing clear dialog: ${e.message}")
        }
    }

    fun installApk(source: String) {
        try {
            showLoading()
            viewModel.install(source, userID)
        } catch (e: Exception) {
            Log.e(TAG, "Error installing APK: ${e.message}")
            hideLoading()
        }
    }

    private fun scanUser() {
        try {
            (requireActivity() as? MainActivity)?.scanUser()
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning user: ${e.message}")
        }
    }

    private fun showLoading() {
        try {
            if(requireActivity() is LoadingActivity){
                (requireActivity() as LoadingActivity).showLoading()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error showing loading: ${e.message}")
        }
    }

    private fun hideLoading() {
        try {
            if(requireActivity() is LoadingActivity){
                (requireActivity() as LoadingActivity).hideLoading()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error hiding loading: ${e.message}")
        }
    }
}
