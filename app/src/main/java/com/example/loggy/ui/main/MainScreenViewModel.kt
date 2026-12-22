package com.example.loggy.ui.main

import android.app.Application
import android.content.ContentUris
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.loggy.camera.LoggyCameraManager
import com.example.loggy.data.AppSettings
import com.example.loggy.data.DataRepository
import com.example.loggy.data.DefaultDataRepository
import com.example.loggy.data.LoggyMediaItem
import com.example.loggy.pipeline.DeviceThermalInfo
import com.example.loggy.pipeline.DeviceThermalManager
import com.example.loggy.sensors.GyroSensorManager
import com.example.loggy.utils.StorageStatsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainScreenViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: DataRepository = DefaultDataRepository(application.applicationContext)
    val settingsFlow: StateFlow<AppSettings> = repository.settingsFlow

    private val cameraManager = LoggyCameraManager(application.applicationContext)

    private val gyroManager = GyroSensorManager(application.applicationContext)
    val gyroOrientation: StateFlow<Pair<Float, Float>> = gyroManager.orientationFlow

    private val thermalManager = DeviceThermalManager(application.applicationContext)
    val thermalInfo: StateFlow<DeviceThermalInfo> = thermalManager.thermalInfo

    private val _storageInfo = MutableStateFlow(StorageStatsManager.StorageInfo(0.45f, "1h 23m"))
    val storageInfo: StateFlow<StorageStatsManager.StorageInfo> = _storageInfo.asStateFlow()

    private val _audioLevels = MutableStateFlow(Pair(0.04f, 0.04f))
    val audioLevels: StateFlow<Pair<Float, Float>> = _audioLevels.asStateFlow()

    private val _histogramBins = MutableStateFlow(List(96) { 0.05f })
    val histogramBins: StateFlow<List<Float>> = _histogramBins.asStateFlow()

    private val _mediaFiles = MutableStateFlow<List<LoggyMediaItem>>(emptyList())
    val mediaFiles: StateFlow<List<LoggyMediaItem>> = _mediaFiles.asStateFlow()

    private val _supportedResolutions = MutableStateFlow(listOf("1080p", "4K"))
    val supportedResolutions: StateFlow<List<String>> = _supportedResolutions.asStateFlow()

    private val _supportedFpsList = MutableStateFlow(listOf("24", "25", "30", "60"))
    val supportedFpsList: StateFlow<List<String>> = _supportedFpsList.asStateFlow()

    init {
        gyroManager.start()
        thermalManager.start()

        // Storage stats update loop
        viewModelScope.launch {
            while (true) {
                val bitrate = settingsFlow.value.bitrateBps
                _storageInfo.value = StorageStatsManager.getStorageInfo(bitrate)
                delay(3000L)
            }
        }

        // Query active camera capabilities dynamically when bitDepth changes
        viewModelScope.launch(Dispatchers.IO) {
            settingsFlow.map { it.bitDepth }.distinctUntilChanged().collect { bitDepth ->
                val bestId = cameraManager.findBestCameraId()
                if (bestId != null) {
                    val resList = cameraManager.getSupportedResolutions(bestId)
                    val fpsList = cameraManager.getSupportedFpsList(bestId, bitDepth)
                    _supportedResolutions.value = resList
                    _supportedFpsList.value = fpsList
                }
            }
        }

        // Load media files
        loadMediaFiles()
    }

    fun refreshSupportedFps(cameraId: String, bitDepth: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val fpsList = cameraManager.getSupportedFpsList(cameraId, bitDepth)
            _supportedFpsList.value = fpsList
        }
    }

    fun loadMediaFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>().applicationContext
            val items = mutableListOf<LoggyMediaItem>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED
            )
            val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%Movies/Loggy%")
            val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

            try {
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: "Video"
                        val duration = cursor.getLong(durCol)
                        val size = cursor.getLong(sizeCol)
                        val date = cursor.getLong(dateCol)
                        val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)

                        items.add(LoggyMediaItem(id, contentUri, name, duration, size, date))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            _mediaFiles.value = items
        }
    }

    fun updateAudioLevels(left: Float, right: Float) {
        _audioLevels.value = Pair(left.coerceIn(0f, 1f), right.coerceIn(0f, 1f))
    }

    private var lastHistogramBins: List<Float> = List(96) { 0.05f }

    fun updateHistogramBins(bins: List<Float>) {
        if (bins.size == 96) {
            val smoothed = ArrayList<Float>(96)
            for (i in 0 until 96) {
                val prev = lastHistogramBins.getOrElse(i) { 0.05f }
                val curr = bins[i]
                smoothed.add(prev * 0.35f + curr * 0.65f)
            }
            lastHistogramBins = smoothed
            _histogramBins.value = smoothed
        } else {
            _histogramBins.value = bins
        }
    }

    fun updateSettings(update: (AppSettings) -> AppSettings) {
        repository.updateSettings(update)
    }

    override fun onCleared() {
        super.onCleared()
        gyroManager.stop()
        thermalManager.stop()
    }
}
