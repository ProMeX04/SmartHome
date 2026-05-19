package com.lyratmini.jarvis

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private const val CAMERA_TOOL_TAG = "LivingRoomCameraTool"

class LivingRoomCameraTool(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
) {
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    var surfaceProvider: androidx.camera.core.Preview.SurfaceProvider? = null

    fun stop() {
        runCatching { unbindAllBlocking(ProcessCameraProvider.getInstance(context).get()) }
    }

    fun captureJpegBlocking(timeoutSeconds: Long = 15): ByteArray {
        val provider = ProcessCameraProvider.getInstance(context).get(5, TimeUnit.SECONDS)
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            runCatching {
                Log.d(CAMERA_TOOL_TAG, "capture attempt ${attempt + 1}")
                return captureFrameBlocking(provider, timeoutSeconds)
            }.onFailure { error ->
                lastError = error
                Log.e(CAMERA_TOOL_TAG, "capture attempt ${attempt + 1} failed", error)
                unbindAllBlocking(provider)
                Thread.sleep(400)
            }
        }
        throw lastError ?: IllegalStateException("Living room camera failed")
    }

    private fun captureFrameBlocking(provider: ProcessCameraProvider, timeoutSeconds: Long): ByteArray {
        val frameLatch = CountDownLatch(1)
        val capturedBytes = AtomicReference<ByteArray?>()
        val capturedError = AtomicReference<Throwable?>()
        val imageAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setTargetResolution(android.util.Size(640, 480))
            .build()
            .also { analysis ->
                analysis.setAnalyzer(cameraExecutor) { image ->
                    if (capturedBytes.get() == null && capturedError.get() == null) {
                        runCatching { image.toJpegBytes(88) }
                            .onSuccess(capturedBytes::set)
                            .onFailure(capturedError::set)
                        frameLatch.countDown()
                    }
                    runCatching { image.close() }
                }
            }
        
        val preview = androidx.camera.core.Preview.Builder().build()
        mainHandler.post {
            surfaceProvider?.let { provider ->
                preview.setSurfaceProvider(provider)
            }
        }

        bindAnalysisBlocking(provider, imageAnalysis, preview)
        if (!frameLatch.await(timeoutSeconds, TimeUnit.SECONDS)) {
            unbindAllBlocking(provider)
            error("Living room camera produced no frames")
        }
        unbindAllBlocking(provider)
        capturedError.get()?.let { throw it }
        return capturedBytes.get() ?: error("Living room camera returned no image")
    }

    private fun bindAnalysisBlocking(
        provider: ProcessCameraProvider,
        imageAnalysis: ImageAnalysis,
        preview: androidx.camera.core.Preview,
    ) {
        val latch = CountDownLatch(1)
        val bindError = AtomicReference<Throwable?>()
        mainHandler.post {
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis,
                )
            }.onFailure(bindError::set)
            latch.countDown()
        }
        if (!latch.await(5, TimeUnit.SECONDS)) {
            error("Living room camera bind timed out")
        }
        bindError.get()?.let { throw it }
    }

    private fun unbindAllBlocking(provider: ProcessCameraProvider) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            provider.unbindAll()
            return
        }
        val latch = CountDownLatch(1)
        mainHandler.post {
            runCatching { provider.unbindAll() }
            latch.countDown()
        }
        latch.await(3, TimeUnit.SECONDS)
    }

    private fun ImageProxy.toJpegBytes(quality: Int): ByteArray {
        val nv21 = yuv420ToNv21()
        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        return ByteArrayOutputStream().use { output ->
            if (!yuvImage.compressToJpeg(Rect(0, 0, width, height), quality, output)) {
                error("Could not encode camera frame")
            }
            output.toByteArray()
        }
    }

    private fun ImageProxy.yuv420ToNv21(): ByteArray {
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val nv21 = ByteArray(width * height * 3 / 2)

        copyPlane(
            buffer = yPlane.buffer,
            width = width,
            height = height,
            rowStride = yPlane.rowStride,
            pixelStride = yPlane.pixelStride,
            output = nv21,
            outputOffset = 0,
            outputPixelStride = 1,
        )

        val chromaHeight = height / 2
        val chromaWidth = width / 2
        copyPlane(
            buffer = vPlane.buffer,
            width = chromaWidth,
            height = chromaHeight,
            rowStride = vPlane.rowStride,
            pixelStride = vPlane.pixelStride,
            output = nv21,
            outputOffset = width * height,
            outputPixelStride = 2,
        )
        copyPlane(
            buffer = uPlane.buffer,
            width = chromaWidth,
            height = chromaHeight,
            rowStride = uPlane.rowStride,
            pixelStride = uPlane.pixelStride,
            output = nv21,
            outputOffset = width * height + 1,
            outputPixelStride = 2,
        )
        return nv21
    }

    private fun copyPlane(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        output: ByteArray,
        outputOffset: Int,
        outputPixelStride: Int,
    ) {
        val row = ByteArray(rowStride)
        var outputIndex = outputOffset
        for (rowIndex in 0 until height) {
            val bytesPerRow = if (rowIndex == height - 1) {
                minOf(rowStride, buffer.remaining())
            } else {
                rowStride
            }
            buffer.get(row, 0, bytesPerRow)
            for (columnIndex in 0 until width) {
                output[outputIndex] = row[columnIndex * pixelStride]
                outputIndex += outputPixelStride
            }
        }
        buffer.rewind()
    }
}
