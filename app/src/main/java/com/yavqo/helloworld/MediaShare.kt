package com.yavqo.helloworld

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.ByteArrayOutputStream

/**
 * Shares camera frames with Sunlight. Uses Camera2, makes one JPEG per second
 * from the YUV preview stream and sends it to [onFrame].
 */
internal class CameraShare(
    private val context: Context,
    private val onFrame: (ByteArray) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val lock = Any()
    private var facing = CameraCharacteristics.LENS_FACING_BACK
    private var generation = 0
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var sensorOrientation = 90
    @Volatile private var lastFrameAt = 0L
    @Volatile private var stopped = false

    val isFront: Boolean
        get() = synchronized(lock) { facing == CameraCharacteristics.LENS_FACING_FRONT }

    fun start(front: Boolean) {
        synchronized(lock) {
            stopped = false
            facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            openLocked()
        }
    }

    fun stop() {
        synchronized(lock) {
            stopped = true
            closeLocked()
        }
    }

    fun flip() {
        synchronized(lock) {
            facing = if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                CameraCharacteristics.LENS_FACING_BACK
            } else {
                CameraCharacteristics.LENS_FACING_FRONT
            }
            closeLocked()
            openLocked()
        }
    }

    @SuppressLint("MissingPermission")
    private fun openLocked() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onError("Camera permission is needed.")
            return
        }
        val manager = runCatching { context.getSystemService(Context.CAMERA_SERVICE) as CameraManager }.getOrNull()
        if (manager == null) {
            onError("No camera on this phone.")
            return
        }
        val id = runCatching {
            manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
            }
        }.getOrNull()
        if (id == null) {
            onError(if (facing == CameraCharacteristics.LENS_FACING_FRONT) "No front camera on this phone." else "No back camera on this phone.")
            return
        }
        val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
        sensorOrientation = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val map = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.filter { it.width > 0 && it.height > 0 }.orEmpty()
        val size = sizes.filter { it.width <= 960 && it.height <= 960 }.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: android.util.Size(640, 480)
        val g = ++generation
        val t = HandlerThread("CameraShare").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        reader = r
        r.setOnImageAvailableListener({ imageReader ->
            val image = runCatching { imageReader.acquireLatestImage() }.getOrNull()
                ?: return@setOnImageAvailableListener
            try {
                if (stopped || g != generation) return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                if (now - lastFrameAt < 900) return@setOnImageAvailableListener
                lastFrameAt = now
                val jpeg = imageToJpeg(image, rotationDegrees())
                if (jpeg != null && !stopped && g == generation) onFrame(jpeg)
            } catch (_: Exception) {
            } finally {
                runCatching { image.close() }
            }
        }, h)
        val callback = object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                synchronized(lock) {
                    if (stopped || g != generation) {
                        runCatching { camera.close() }
                        return
                    }
                    device = camera
                    createSessionLocked(camera, r, h, g)
                }
            }

            override fun onDisconnected(camera: CameraDevice) {
                runCatching { camera.close() }
            }

            override fun onError(camera: CameraDevice, error: Int) {
                runCatching { camera.close() }
                if (!stopped && g == generation) onError("Can't open the camera.")
            }
        }
        runCatching { manager.openCamera(id, callback, h) }.onFailure {
            if (!stopped && g == generation) onError("Can't open the camera.")
        }
    }

    @Suppress("DEPRECATION")
    private fun createSessionLocked(camera: CameraDevice, r: ImageReader, h: Handler, g: Int) {
        runCatching {
            camera.createCaptureSession(
                listOf(r.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        synchronized(lock) {
                            if (stopped || g != generation) {
                                runCatching { s.close() }
                                return
                            }
                            session = s
                            val request = runCatching {
                                camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(r.surface)
                                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                }.build()
                            }.getOrNull()
                            if (request == null) {
                                onError("Can't start the camera.")
                                return
                            }
                            runCatching { s.setRepeatingRequest(request, null, h) }
                        }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        if (!stopped && g == generation) onError("Can't start the camera.")
                    }
                },
                h,
            )
        }.onFailure {
            if (!stopped && g == generation) onError("Can't start the camera.")
        }
    }

    private fun closeLocked() {
        generation++
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        runCatching { reader?.close() }
        reader = null
        runCatching { thread?.quitSafely() }
        thread = null
        handler = null
    }

    @Suppress("DEPRECATION")
    private fun rotationDegrees(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val rotation = runCatching { wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0 }.getOrDefault(Surface.ROTATION_0)
        val degrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrientation + degrees) % 360
        } else {
            (sensorOrientation - degrees + 360) % 360
        }
    }

    private fun imageToJpeg(image: Image, rotation: Int): ByteArray? {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return null
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRow = yPlane.rowStride
        val yPixel = yPlane.pixelStride
        val uRow = uPlane.rowStride
        val uPixel = uPlane.pixelStride
        val vRow = vPlane.rowStride
        val vPixel = vPlane.pixelStride
        val nv21 = ByteArray(w * h * 3 / 2)
        var pos = 0
        for (row in 0 until h) {
            val base = row * yRow
            for (col in 0 until w) nv21[pos++] = yBuf.get(base + col * yPixel)
        }
        val cw = w / 2
        val ch = h / 2
        for (row in 0 until ch) {
            val ub = row * uRow
            val vb = row * vRow
            for (col in 0 until cw) {
                nv21[pos++] = vBuf.get(vb + col * vPixel)
                nv21[pos++] = uBuf.get(ub + col * uPixel)
            }
        }
        val out = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 55, out)
        val raw = out.toByteArray()
        if (rotation == 0) return raw
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return raw
        val rotated = runCatching {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        }.getOrNull()
        if (rotated == null) {
            bmp.recycle()
            return raw
        }
        val out2 = ByteArrayOutputStream()
        rotated.compress(Bitmap.CompressFormat.JPEG, 55, out2)
        if (rotated !== bmp) rotated.recycle()
        bmp.recycle()
        return out2.toByteArray()
    }
}

/** Bridge between the screen capture service and the call screen. */
internal object ScreenShareSink {
    @Volatile var onFrame: ((ByteArray) -> Unit)? = null
    @Volatile var onStopped: (() -> Unit)? = null
}

/**
 * Foreground service that captures the screen with MediaProjection and sends
 * one JPEG frame per second to [ScreenShareSink.onFrame].
 */
class ScreenShareService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (projection != null || resultCode == 0 || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = buildNotification()
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        }.onFailure {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull()
        if (proj == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        projection = proj
        proj.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    stopSelf()
                }
            },
            Handler(Looper.getMainLooper()),
        )
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = if (Build.VERSION.SDK_INT >= 30) {
            wm.maximumWindowMetrics.bounds
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
        val fullW = bounds.width().coerceAtLeast(2)
        val fullH = bounds.height().coerceAtLeast(2)
        val scale = minOf(1f, 768f / maxOf(fullW, fullH))
        val capW = ((fullW * scale).toInt().coerceAtLeast(2)) and 1.inv()
        val capH = ((fullH * scale).toInt().coerceAtLeast(2)) and 1.inv()
        val density = resources.displayMetrics.densityDpi
        val r = runCatching { ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2) }.getOrNull()
        if (r == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        reader = r
        val d = runCatching {
            proj.createVirtualDisplay(
                "SunlightScreen",
                capW,
                capH,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                r.surface,
                null,
                null,
            )
        }.getOrNull()
        if (d == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        display = d
        running = true
        thread = Thread({ captureLoop() }, "ScreenShare").also { it.start() }
        return START_NOT_STICKY
    }

    private fun captureLoop() {
        while (running) {
            val start = System.currentTimeMillis()
            val image = runCatching { reader?.acquireLatestImage() }.getOrNull()
            if (image != null) {
                try {
                    val plane = image.planes[0]
                    val w = image.width
                    val h = image.height
                    val pixelStride = plane.pixelStride.coerceAtLeast(1)
                    val padding = plane.rowStride - pixelStride * w
                    val paddedW = w + padding / pixelStride
                    val bmp = Bitmap.createBitmap(paddedW, h, Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(plane.buffer)
                    val cropped = if (paddedW != w) Bitmap.createBitmap(bmp, 0, 0, w, h) else bmp
                    if (cropped !== bmp) bmp.recycle()
                    val out = ByteArrayOutputStream()
                    cropped.compress(Bitmap.CompressFormat.JPEG, 60, out)
                    cropped.recycle()
                    val bytes = out.toByteArray()
                    if (running) ScreenShareSink.onFrame?.invoke(bytes)
                } catch (_: Exception) {
                } finally {
                    runCatching { image.close() }
                }
            }
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 900 && running) runCatching { Thread.sleep(900 - elapsed) }
        }
    }

    override fun onDestroy() {
        running = false
        val t = thread
        thread = null
        runCatching { display?.release() }
        display = null
        runCatching { reader?.close() }
        reader = null
        runCatching { projection?.stop() }
        projection = null
        runCatching { t?.interrupt() }
        val cb = ScreenShareSink.onStopped
        ScreenShareSink.onFrame = null
        ScreenShareSink.onStopped = null
        cb?.invoke()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val channelId = CHANNEL_ID
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "Screen share", NotificationManager.IMPORTANCE_LOW),
                )
            }
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_sparkle)
            .setContentTitle("Sharing your screen with Sunlight")
            .setContentText("Tap to go back to the call")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    internal companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "result_data"
        private const val CHANNEL_ID = "sunlight_screen_share"
        private const val NOTIFICATION_ID = 4201

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenShareService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenShareService::class.java))
        }
    }
}
