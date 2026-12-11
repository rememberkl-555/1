package com.example.mcp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import com.example.service.DroidCtlRuntimeState
import com.example.service.DroidCtlService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

data class ScreenshotCaptureResult(
    val base64Png: String,
    val width: Int,
    val height: Int,
    val byteSize: Int
)

class ScreenshotUnauthorizedException(
    val sinceBoot: Boolean,
    message: String
) : IllegalStateException(message)

object ScreenCaptureHelper {

    suspend fun capture(context: Context): Result<ScreenshotCaptureResult> {
        val consent = DroidCtlRuntimeState.getMediaProjectionConsent()
        if (consent == null) {
            val sinceBoot = DroidCtlRuntimeState.isScreenshotUnauthorizedSinceBoot()
            DroidCtlService.notifyNeedsScreenshotConsent(context)
            return Result.failure(
                ScreenshotUnauthorizedException(
                    sinceBoot = sinceBoot,
                    message = "尚未授予 MediaProjection 屏幕截图权限。请打开 DroidCtl → 状态页 → 点击「屏幕截图授权」开启后再试。"
                )
            )
        }

        val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return Result.failure(IllegalStateException("当前设备不支持 MediaProjectionManager。"))

        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(360)
        val height = metrics.heightPixels.coerceAtLeast(640)
        val densityDpi = metrics.densityDpi.coerceAtLeast(160)

        val handlerThread = HandlerThread("DroidCtlScreenCapture").apply { start() }
        val handler = Handler(handlerThread.looper)
        val deferred = CompletableDeferred<Result<ScreenshotCaptureResult>>()
        val capturedOnce = AtomicBoolean(false)

        var projection: MediaProjection? = null
        var imageReader: ImageReader? = null
        var virtualDisplay: android.hardware.display.VirtualDisplay? = null

        try {
            projection = projectionManager.getMediaProjection(consent.first, consent.second)
            if (projection == null) {
                DroidCtlRuntimeState.clearMediaProjectionConsent()
                DroidCtlService.notifyNeedsScreenshotConsent(context)
                return Result.failure(
                    ScreenshotUnauthorizedException(
                        sinceBoot = false,
                        message = "MediaProjection 授权令牌已过期，请打开 DroidCtl → 状态页重新点击「屏幕截图授权」。"
                    )
                )
            }

            projection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        DroidCtlRuntimeState.clearMediaProjectionConsent()
                        DroidCtlService.notifyNeedsScreenshotConsent(context)
                        if (!deferred.isCompleted) {
                            deferred.complete(
                                Result.failure(
                                    ScreenshotUnauthorizedException(
                                        sinceBoot = false,
                                        message = "系统已停止 MediaProjection 投屏会话，请回到 DroidCtl → 状态页重新授权。"
                                    )
                                )
                            )
                        }
                    }
                },
                handler
            )

            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader.setOnImageAvailableListener(
                { reader ->
                    if (!capturedOnce.compareAndSet(false, true)) return@setOnImageAvailableListener
                    try {
                        val image = reader.acquireLatestImage()
                        if (image == null) {
                            capturedOnce.set(false)
                            return@setOnImageAvailableListener
                        }
                        image.use { img ->
                            val plane = img.planes[0]
                            val buffer = plane.buffer
                            val pixelStride = plane.pixelStride
                            val rowStride = plane.rowStride
                            val rowPadding = rowStride - pixelStride * width
                            val paddedBitmap = Bitmap.createBitmap(
                                width + rowPadding / pixelStride,
                                height,
                                Bitmap.Config.ARGB_8888
                            )
                            paddedBitmap.copyPixelsFromBuffer(buffer)
                            val cropped = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
                            paddedBitmap.recycle()

                            val out = ByteArrayOutputStream()
                            cropped.compress(Bitmap.CompressFormat.PNG, 90, out)
                            cropped.recycle()

                            val pngBytes = out.toByteArray()
                            val b64 = Base64.encodeToString(pngBytes, Base64.NO_WRAP)
                            deferred.complete(
                                Result.success(
                                    ScreenshotCaptureResult(
                                        base64Png = b64,
                                        width = width,
                                        height = height,
                                        byteSize = pngBytes.size
                                    )
                                )
                            )
                        }
                    } catch (e: Exception) {
                        deferred.complete(Result.failure(e))
                    }
                },
                handler
            )

            virtualDisplay = projection.createVirtualDisplay(
                "DroidCtlCapture",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null,
                handler
            )

            return withTimeoutOrNull(5_000L) { deferred.await() }
                ?: Result.failure(IllegalStateException("等待 MediaProjection 屏幕帧超时。"))
        } catch (e: SecurityException) {
            DroidCtlRuntimeState.clearMediaProjectionConsent()
            DroidCtlService.notifyNeedsScreenshotConsent(context)
            return Result.failure(
                ScreenshotUnauthorizedException(
                    sinceBoot = false,
                    message = "MediaProjection 权限被系统拒绝（${e.message}），请回到 DroidCtl → 状态页重新授权。"
                )
            )
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            runCatching { virtualDisplay?.release() }
            runCatching { imageReader?.close() }
            runCatching { projection?.stop() }
            runCatching { handlerThread.quitSafely() }
        }
    }
}
