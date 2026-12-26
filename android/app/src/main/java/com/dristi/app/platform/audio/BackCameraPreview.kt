package com.dristi.app.platform.audio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.dristi.app.core.log.Log

/**
 * Lightweight Camera2 preview locked to the back-facing camera ([CameraCharacteristics.LENS_FACING_BACK]).
 * Requires `Manifest.permission.CAMERA` to be granted before composition.
 */
@Composable
fun BackCameraPreview(
    modifier: Modifier = Modifier,
    onUnavailable: () -> Unit = {},
) {
    val context = LocalContext.current
    val controller = remember(context) { BackCameraController(context.applicationContext, onUnavailable) }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = controller.surfaceTextureListener
            }
        },
        update = { view ->
            if (view.isAvailable) {
                view.surfaceTexture?.let { controller.openIfNeeded(it, view.width, view.height) }
            }
        },
    )
}

private class BackCameraController(
    private val context: Context,
    private val onUnavailable: () -> Unit,
) {
    private var handlerThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var isOpening = false
    private var released = false

    val surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            openIfNeeded(surface, width, height)
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            closeCamera()
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    }

    @SuppressLint("MissingPermission")
    fun openIfNeeded(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        if (released || cameraDevice != null || isOpening) return
        val manager = context.getSystemService(CameraManager::class.java) ?: run {
            onUnavailable()
            return
        }
        val backCameraId = findBackCameraId(manager) ?: run {
            onUnavailable()
            return
        }

        isOpening = true
        ensureBackgroundThread()

        runCatching {
            val previewSize = choosePreviewSize(manager, backCameraId, width, height)
            if (previewSize != null) {
                surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            }
            val surface = Surface(surfaceTexture)
            previewSurface = surface

            manager.openCamera(
                backCameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        isOpening = false
                        if (released) {
                            device.close()
                            return
                        }
                        cameraDevice = device
                        createPreviewSession(device, surface)
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        isOpening = false
                        device.close()
                        if (cameraDevice === device) cameraDevice = null
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        isOpening = false
                        Log.w(TAG, "Camera2 error code=$error")
                        device.close()
                        if (cameraDevice === device) cameraDevice = null
                        onUnavailable()
                    }
                },
                backgroundHandler,
            )
        }.onFailure { e ->
            isOpening = false
            Log.w(TAG, "Failed to open back camera: ${e.message}")
            onUnavailable()
        }
    }

    private fun createPreviewSession(device: CameraDevice, surface: Surface) {
        runCatching {
            val requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
            @Suppress("DEPRECATION")
            device.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (released || cameraDevice !== device) {
                            session.close()
                            return
                        }
                        captureSession = session
                        runCatching {
                            session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                        }.onFailure { e ->
                            Log.w(TAG, "Repeating preview request failed: ${e.message}")
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "Camera2 preview session configure failed")
                        onUnavailable()
                    }
                },
                backgroundHandler,
            )
        }.onFailure { e ->
            Log.w(TAG, "Failed to create capture session: ${e.message}")
            onUnavailable()
        }
    }

    private fun findBackCameraId(manager: CameraManager): String? {
        return runCatching {
            manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
        }.getOrNull()
    }

    private fun choosePreviewSize(
        manager: CameraManager,
        cameraId: String,
        targetWidth: Int,
        targetHeight: Int,
    ): android.util.Size? {
        val map = runCatching {
            manager.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        }.getOrNull() ?: return null
        val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return null
        val maxPixels = 1280 * 720
        val capped = sizes.filter { it.width * it.height <= maxPixels }
        val candidates = if (capped.isNotEmpty()) capped else sizes.toList()
        val targetArea = (targetWidth * targetHeight).coerceAtLeast(1)
        return candidates.minByOrNull { kotlin.math.abs(it.width * it.height - targetArea) }
    }

    private fun ensureBackgroundThread() {
        if (handlerThread != null) return
        val thread = HandlerThread("DristiBackCamera").apply { start() }
        handlerThread = thread
        backgroundHandler = Handler(thread.looper)
    }

    private fun closeCamera() {
        isOpening = false
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { previewSurface?.release() }
        previewSurface = null
    }

    fun release() {
        released = true
        closeCamera()
        handlerThread?.quitSafely()
        handlerThread = null
        backgroundHandler = null
    }

    companion object {
        private const val TAG = "BackCameraPreview"
    }
}
