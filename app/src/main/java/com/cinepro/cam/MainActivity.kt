package com.cinepro.cam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinepro.cam.ui.CameraScreen
import com.cinepro.cam.ui.CameraViewModel
import com.cinepro.cam.ui.theme.CineProTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CameraViewModel by viewModels()
    private var corePermissionsGranted by mutableStateOf(false)
    private var originalWindowBrightness: Float = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        corePermissionsGranted = hasCorePermissions()
        if (corePermissionsGranted) {
            viewModel.onPermissionsGranted()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        originalWindowBrightness = window.attributes.screenBrightness

        hideSystemBarsForCinemaViewfinder()

        corePermissionsGranted = hasCorePermissions()
        if (corePermissionsGranted) {
            viewModel.onPermissionsGranted()
        } else {
            requestAllRequiredPermissions()
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            CineProTheme(glassTheme = uiState.glassTheme) {

                // Auto-boost screen brightness to 100% when Front RGB Edge Light is enabled
                LaunchedEffect(uiState.rgbLight.enabled) {
                    applyScreenBrightnessBoost(uiState.rgbLight.enabled)
                }

                DisposableEffect(Unit) {
                    onDispose {
                        applyScreenBrightnessBoost(false)
                    }
                }

                CameraScreen(
                    uiState = uiState,
                    permissionsGranted = corePermissionsGranted,
                    onRequestPermissions = { requestAllRequiredPermissions() },
                    onOpenLastVideo = { uri -> openVideoInGallery(uri) },
                    viewModel = viewModel
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBarsForCinemaViewfinder()
        corePermissionsGranted = hasCorePermissions()
        if (corePermissionsGranted) {
            viewModel.onPermissionsGranted()
            viewModel.onResume()
        }
        applyScreenBrightnessBoost(viewModel.uiState.value.rgbLight.enabled)
    }

    override fun onPause() {
        applyScreenBrightnessBoost(false)
        viewModel.onPause()
        super.onPause()
    }

    private fun applyScreenBrightnessBoost(boostToMax: Boolean) {
        val params = window.attributes
        val target = if (boostToMax) 1.0f else originalWindowBrightness
        if (params.screenBrightness != target) {
            params.screenBrightness = target
            window.attributes = params
        }
    }

    private fun hideSystemBarsForCinemaViewfinder() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }

    private fun hasCorePermissions(): Boolean {
        val cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return cam && mic
    }

    private fun requestAllRequiredPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun openVideoInGallery(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
