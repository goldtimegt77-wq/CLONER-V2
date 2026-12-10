package top.niunaijun.blackboxa.view.fake


import android.app.Activity
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivityOsmdroidBinding
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.util.toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder



class FollowMyLocationOverlay : AppCompatActivity() {
    val TAG: String = "FollowMyLocationOverlay"

    private val REQUEST_PERMISSIONS_REQUEST_CODE = 1

    private val binding: ActivityOsmdroidBinding by inflate()

    lateinit var startPoint: GeoPoint
    private lateinit var marker: Marker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        

        
        
        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this))
        
        
        
        
        
        

        
        setContentView(binding.root)

        val location: BLocation? = intent.getParcelableExtra("location")

        // Belum ada lokasi diatur: mulai dari tengah Indonesia (sekitar Kalimantan Tengah),
        // supaya tampilan awal mencakup seluruh Indonesia dan tinggal dicubit-perbesar
        // ke kota yang diinginkan.
        startPoint = if (location == null) {
            GeoPoint(-2.5, 117.5)
        } else {
            GeoPoint(location.latitude, location.longitude)
        }


        marker = Marker(binding.map)
        marker.position = startPoint
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        binding.map.overlays.add(marker)

        val mReceive: MapEventsReceiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                movePinTo(p, true)
                return false
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                return false
            }
        }
        binding.map.overlays.add(MapEventsOverlay(mReceive))

        // Cubit dua jari untuk zoom in/zoom out seperti Google Maps.
        binding.map.setMultiTouchControls(true)
        binding.map.setBuiltInZoomControls(false)
        binding.map.minZoomLevel = 4.0
        binding.map.maxZoomLevel = 20.0
        binding.map.setTileSource(TileSourceFactory.MAPNIK)

        val mapController = binding.map.controller
        // Lokasi yang sudah pernah diatur: perbesar langsung ke titik itu.
        // Belum pernah diatur: mulai dari tampilan seluruh Indonesia, lalu cubit untuk perbesar.
        mapController.setZoom(if (location == null) 4.5 else 15.0)
        mapController.setCenter(startPoint)

        setupSearchBar()
    }

    private fun movePinTo(p: GeoPoint, showToast: Boolean) {
        startPoint = p
        marker.position = p
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        binding.map.invalidate()
        if (showToast) {
            toast(String.format("%.6f, %.6f", p.latitude, p.longitude))
        }
    }

    private fun setupSearchBar() {
        binding.searchButton.setOnClickListener { searchPlace() }
        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchPlace()
                true
            } else {
                false
            }
        }
    }

    private fun searchPlace() {
        val query = binding.searchInput.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) return

        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.searchInput.windowToken, 0)
        toast(getString(R.string.searching_place))

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { findPlace(query) }
            if (result == null) {
                toast(getString(R.string.place_not_found))
                return@launch
            }
            val point = GeoPoint(result.first, result.second)
            movePinTo(point, false)
            binding.map.controller.animateTo(point)
            binding.map.controller.setZoom(16.0)
            toast(String.format("%.6f, %.6f", point.latitude, point.longitude))
        }
    }

    /**
     * Mencari koordinat sebuah tempat lewat Nominatim (layanan pencarian milik
     * OpenStreetMap, sumber peta yang sama dipakai di atas), dibatasi ke Indonesia.
     * Mengembalikan null bila tidak ditemukan atau gagal terhubung ke internet.
     */
    private fun findPlace(query: String): Pair<Double, Double>? {
        return try {
            val url = URL(
                "https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=id&q=" +
                    URLEncoder.encode(query, "UTF-8")
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "BlackBoxCloner-FakeLocation/1.0")
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            conn.disconnect()
            val arr = JSONArray(body)
            if (arr.length() == 0) return null
            val item = arr.getJSONObject(0)
            Pair(item.getString("lat").toDouble(), item.getString("lon").toDouble())
        } catch (e: Exception) {
            toast(getString(R.string.place_search_error))
            null
        }
    }

    override fun onBackPressed() {
        finishWithResult(startPoint)
    }

    override fun onResume() {
        super.onResume()
        
        
        
        
        binding.map.onResume() 
    }

    override fun onPause() {
        super.onPause()
        
        
        
        
        binding.map.onPause()  
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        val permissionsToRequest = ArrayList<String>()
        var i = 0
        while (i < grantResults.size) {
            permissionsToRequest.add(permissions[i])
            i++
        }
        if (permissionsToRequest.size > 0) {
            ActivityCompat.requestPermissions(
                this,
                permissionsToRequest.toTypedArray(),
                REQUEST_PERMISSIONS_REQUEST_CODE
            )
        }
    }

    private fun finishWithResult(geoPoint: GeoPoint) {
        intent.putExtra("latitude", geoPoint.latitude)
        intent.putExtra("longitude", geoPoint.longitude)
        setResult(Activity.RESULT_OK, intent)
        val imm: InputMethodManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        window.peekDecorView()?.run {
            imm.hideSoftInputFromWindow(windowToken, 0)
        }
        finish()
    }

}