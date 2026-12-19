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
import top.niunaijun.blackbox.utils.Slog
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

    private val viewBinding: FragmentAppsBinding by inflate()

    private var popupMenu: PopupMenu? = null
    private val appsAdapter = AppsAdapter()
    private var serviceCallbackRegistered = false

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

            mAdapter.setItemClickListener { _, data, _ ->
                try {
                    if (appsAdapter.selectionMode) {
                        toggleSelection(data.packageName)
                        return@setItemClickListener
                    }
                    showLoading()
                    viewModel.launchApk(data.packageName, userID)
                } catch (e: Exception) {
                    Log.e(TAG, "Error launching app: ${e.message}")
                    hideLoading()
                }
            }

            interceptTouch()
            setOnLongClick()
            setupMultiLaunchBar()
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
            
            
            // Callback didaftarkan SEKALI per fragment. Dulu didaftarkan di setiap onStart
            // sehingga menumpuk (bocor memori) dan memuat ulang daftar berkali-kali.
            if (!serviceCallbackRegistered) {
                serviceCallbackRegistered = true
                try {
                    BlackBoxCore.get().addServiceAvailableCallback {
                        Slog.d(TAG, "Services became available, refreshing app list")

                        viewModel.getInstalledAppsWithRetry(userID)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error registering service available callback: ${e.message}")
                }
            }

            // initData() sudah memuat daftar. Muat ulang di onStart hanya bila masih kosong;
            // sebelumnya setiap kembali dari aplikasi kloning seluruh ikon dimuat ulang (berat).
            if (allApps.isEmpty()) {
                viewModel.getInstalledAppsWithRetry(userID)
            }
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

    private fun setOnLongClick() {
        try {
            mAdapter.setItemLongClickListener { view, data, _ ->
                try {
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

                                    R.id.app_hide_apps -> {
                                        showHideApps(data)
                                    }

                                    R.id.app_hide_from_space -> {
                                        hideFromSpace(data)
                                    }

                                    R.id.app_multi_launch -> {
                                        startSelection(data.packageName)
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

            viewModel.multiLaunchLiveData.observe(viewLifecycleOwner) { result ->
                try {
                    if (result != null && appsAdapter.selectionMode) {
                        exitSelection()
                        toast(getString(R.string.multi_launch_result, result.first, result.second))
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error observing multi launch: ${e.message}")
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
            // Aplikasi yang disembunyikan dari daftar ruang (fitur HMA) tidak ditampilkan.
            val gridHidden = top.niunaijun.blackbox.utils.HideAppList.getGridHidden(userID)
            val visibleApps =
                    if (gridHidden.isEmpty()) allApps
                    else allApps.filter { !gridHidden.contains(it.packageName) }
            val shown =
                    if (q.isEmpty()) {
                        visibleApps
                    } else {
                        visibleApps.filter {
                            it.name.contains(q, ignoreCase = true) ||
                                    it.packageName.contains(q, ignoreCase = true)
                        }
                    }
            mAdapter.setItems(shown)
            if (visibleApps.isEmpty()) {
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

    
    // ---------- "Buka Bersama": pilih beberapa aplikasi lalu buka sekaligus ----------

    private fun setupMultiLaunchBar() {
        try {
            viewBinding.multiLaunchCancel.setOnClickListener { exitSelection() }
            viewBinding.multiLaunchGo.setOnClickListener {
                try {
                    val picked = appsAdapter.selectedPackages.toList()
                    if (picked.isEmpty()) {
                        toast(R.string.multi_launch_none)
                        return@setOnClickListener
                    }
                    viewModel.launchTogether(picked, userID)
                } catch (e: Exception) {
                    Log.e(TAG, "Error launching together: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in setupMultiLaunchBar: ${e.message}")
        }
    }

    private fun startSelection(firstPackage: String) {
        appsAdapter.selectionMode = true
        appsAdapter.selectedPackages.clear()
        appsAdapter.selectedPackages.add(firstPackage)
        viewBinding.multiLaunchBar.visibility = View.VISIBLE
        updateSelectionBar()
        mAdapter.notifyDataSetChanged()
    }

    private fun toggleSelection(packageName: String) {
        if (!appsAdapter.selectedPackages.remove(packageName)) {
            appsAdapter.selectedPackages.add(packageName)
        }
        updateSelectionBar()
        mAdapter.notifyDataSetChanged()
    }

    private fun exitSelection() {
        appsAdapter.selectionMode = false
        appsAdapter.selectedPackages.clear()
        viewBinding.multiLaunchBar.visibility = View.GONE
        mAdapter.notifyDataSetChanged()
    }

    private fun updateSelectionBar() {
        viewBinding.multiLaunchCount.text =
                getString(R.string.multi_launch_count, appsAdapter.selectedPackages.size)
    }

    /** HMA: sembunyikan aplikasi dari daftar ruang ini (bisa dikembalikan lewat menu Aplikasi tersembunyi). */
    private fun hideFromSpace(info: AppInfo) {
        try {
            val set = top.niunaijun.blackbox.utils.HideAppList.getGridHidden(userID).toMutableSet()
            set.add(info.packageName)
            top.niunaijun.blackbox.utils.HideAppList.setGridHidden(userID, set)
            applyFilter()
            toast(R.string.hma_hidden_done)
        } catch (e: Exception) {
            Log.e(TAG, "Error hiding from space: ${e.message}")
        }
    }

    /** Dipanggil dari menu utama: kelola aplikasi yang disembunyikan dari daftar ruang. */
    fun showHiddenManager() {
        try {
            val hidden = top.niunaijun.blackbox.utils.HideAppList.getGridHidden(userID)
            val list = allApps.filter { hidden.contains(it.packageName) }
            if (list.isEmpty()) {
                toast(R.string.hma_hidden_none)
                return
            }
            val names = list.map { it.name }.toTypedArray()
            val keepHidden = BooleanArray(list.size) { true }
            AlertDialog.Builder(requireContext())
                    .setTitle(R.string.hma_hidden_title)
                    .setMultiChoiceItems(names, keepHidden) { _, which, isChecked ->
                        keepHidden[which] = isChecked
                    }
                    .setPositiveButton(R.string.hma_save) { _, _ ->
                        try {
                            val newSet = hidden.toMutableSet()
                            list.forEachIndexed { i, app ->
                                if (!keepHidden[i]) newSet.remove(app.packageName)
                            }
                            top.niunaijun.blackbox.utils.HideAppList.setGridHidden(userID, newSet)
                            applyFilter()
                        } catch (e: Exception) {
                            Log.e(TAG, "Error restoring hidden apps: ${e.message}")
                        }
                    }
                    .setNegativeButton(R.string.device_info_close, null)
                    .show()
        } catch (e: Exception) {
            Log.e(TAG, "Error showing hidden manager: ${e.message}")
        }
    }

    /** Sembunyikan Aplikasi (HMA): pilih aplikasi lain di ruang ini yang tidak boleh dilihat [info]. */
    private fun showHideApps(info: AppInfo) {
        try {
            val others = allApps.filter { it.packageName != info.packageName }
            if (others.isEmpty()) {
                toast(R.string.hma_empty)
                return
            }
            val hidden = top.niunaijun.blackbox.utils.HideAppList.get(userID, info.packageName)
            val names = others.map { it.name }.toTypedArray()
            val checked = BooleanArray(others.size) { hidden.contains(others[it].packageName) }
            AlertDialog.Builder(requireContext())
                    .setTitle(getString(R.string.hma_title, info.name))
                    .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                    .setPositiveButton(R.string.hma_save) { _, _ ->
                        try {
                            val chosen = HashSet<String>()
                            // Pertahankan entri lama yang aplikasinya tidak ada di daftar sekarang
                            hidden.filterTo(chosen) { h -> others.none { it.packageName == h } }
                            others.forEachIndexed { i, app ->
                                if (checked[i]) chosen.add(app.packageName)
                            }
                            top.niunaijun.blackbox.utils.HideAppList.set(userID, info.packageName, chosen)
                            toast(R.string.hma_saved)
                        } catch (e: Exception) {
                            Log.e(TAG, "Error saving hide list: ${e.message}")
                        }
                    }
                    .setNegativeButton(R.string.device_info_close, null)
                    .show()
        } catch (e: Exception) {
            Log.e(TAG, "Error showing hide apps: ${e.message}")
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
