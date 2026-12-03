package app.wakeupjh

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import com.pedro.encoder.video.FormatVideoEncoder
import com.pedro.encoder.video.GetVideoData
import com.pedro.encoder.video.VideoEncoder
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

/**
 * Hardware H.264 (MediaCodec via RootEncoder's VideoEncoder, surface input) fed by a CameraX
 * Preview use case on the same camera binding as motion analysis. Output goes only to [RtspServer].
 * A new encoder (camera rebound after settings) restarts its clock at zero; [RtspServer] keeps RTP time monotonic.
 */
class StreamEncoder(private val server: RtspServer, private val executor: Executor) : GetVideoData {
    private val encoder = AtomicReference<VideoEncoder?>()

    val surfaceProvider = Preview.SurfaceProvider { request -> provide(request) }

    private fun provide(request: SurfaceRequest) {
        val width = request.resolution.width and 1.inv()
        val height = request.resolution.height and 1.inv()
        val next = VideoEncoder(this)
        val prepared = try {
            next.prepareVideoEncoder(width, height, FPS, BITRATE, 0, KEY_FRAME_SECONDS, FormatVideoEncoder.SURFACE)
        } catch (_: RuntimeException) { false }
        val surface = next.inputSurface
        if (!prepared || surface == null) { request.willNotProvideSurface(); return }
        encoder.getAndSet(next)?.stop() // Stopping a codec can block: never under a lock.
        next.start()
        request.provideSurface(surface, executor) {
            encoder.compareAndSet(next, null)
            next.stop()
        }
    }

    /** Asked from RTSP threads; the codec call runs on [executor]. */
    fun requestKeyFrame() { executor.execute { encoder.get()?.takeIf { it.isRunning }?.requestKeyframe() } }

    fun stop() { encoder.getAndSet(null)?.stop() }

    override fun onVideoInfo(sps: ByteBuffer, pps: ByteBuffer?, vps: ByteBuffer?) {
        if (pps == null) return
        server.setParameterSets(bytes(sps), bytes(pps))
    }

    override fun getVideoData(videoBuffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 || info.size <= 0) return
        val view = videoBuffer.duplicate()
        if (view.remaining() != info.size) { view.limit(info.offset + info.size); view.position(info.offset) }
        val data = ByteArray(view.remaining()).also { view.get(it) }
        server.sendAccessUnit(data, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
    }

    override fun onVideoFormat(mediaFormat: MediaFormat) = Unit

    private fun bytes(buffer: ByteBuffer): ByteArray { val view = buffer.duplicate(); view.rewind(); return ByteArray(view.remaining()).also { view.get(it) } }

    companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val FPS = 15
        const val BITRATE = 2_000_000
        const val KEY_FRAME_SECONDS = 2
    }
}
