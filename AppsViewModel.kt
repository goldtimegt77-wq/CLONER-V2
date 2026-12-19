package top.niunaijun.blackboxa.view.apps

import androidx.lifecycle.MutableLiveData
import kotlinx.coroutines.delay
import top.niunaijun.blackboxa.bean.AppInfo
import top.niunaijun.blackboxa.data.AppsRepository
import top.niunaijun.blackboxa.view.base.BaseViewModel
import top.niunaijun.blackbox.utils.Slog
import android.util.Log


class AppsViewModel(private val repo: AppsRepository) : BaseViewModel() {

    val appsLiveData = MutableLiveData<List<AppInfo>>()

    val resultLiveData = MutableLiveData<String>()

    val launchLiveData = MutableLiveData<Boolean>()

    /** Dipakai fitur "Buka Bersama": jumlah aplikasi yang berhasil dibuka dari yang diminta. */
    val multiLaunchLiveData = MutableLiveData<Pair<Int, Int>>()

    
    val updateSortLiveData = MutableLiveData<Boolean>()

    fun getInstalledApps(userId: Int) {
        launchOnUI {
            repo.getVmInstallList(userId, appsLiveData)
        }
    }
    
    
    fun getInstalledAppsWithRetry(userId: Int, maxRetries: Int = 3) {
        var retryCount = 0
        
        fun attemptLoad() {
            launchOnUI {
                repo.getVmInstallList(userId, appsLiveData)
                
                
                val currentApps = appsLiveData.value
                if ((currentApps == null || currentApps.isEmpty()) && retryCount < maxRetries) {
                    retryCount++
                    Slog.d("AppsViewModel", "No apps loaded, retrying... (${retryCount}/${maxRetries})")
                    
                    
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        attemptLoad()
                    }, 1000) 
                }
            }
        }
        
        attemptLoad()
    }

    fun install(source: String, userID: Int) {
        launchOnUI {
            repo.installApk(source, userID, resultLiveData)
        }
    }

    fun unInstall(packageName: String, userID: Int) {
        launchOnUI {
            repo.unInstall(packageName, userID, resultLiveData)
        }
    }

    fun clearApkData(packageName: String,userID: Int){
        launchOnUI {
            repo.clearApkData(packageName,userID,resultLiveData)
        }
    }

    fun launchApk(packageName: String, userID: Int) {
        launchOnUI {
            repo.launchApk(packageName, userID, launchLiveData)
        }
    }

    /**
     * "Buka Bersama": meluncurkan setiap aplikasi di [packageNames] sebagai jendela/task
     * terpisah, dengan jeda singkat antar peluncuran. Jeda ini perlu karena Android bisa
     * menolak beberapa peluncuran aplikasi sekaligus yang terlalu rapat (pembatasan
     * "background activity launch").
     */
    fun launchTogether(packageNames: List<String>, userID: Int) {
        launchOnUI {
            var success = 0
            for ((index, pkg) in packageNames.withIndex()) {
                if (index > 0) delay(450)
                try {
                    if (repo.launchApkMultiWindow(pkg, userID)) success++
                } catch (e: Exception) {
                    Log.e("AppsViewModel", "Error launching together $pkg: ${e.message}")
                }
            }
            multiLaunchLiveData.postValue(Pair(success, packageNames.size))
        }
    }

    fun updateApkOrder(userID: Int,dataList:List<AppInfo>){
        launchOnUI {
            repo.updateApkOrder(userID,dataList)
        }
    }
}