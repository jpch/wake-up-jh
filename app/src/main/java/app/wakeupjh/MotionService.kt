package app.wakeupjh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import java.util.concurrent.Executors

object RuntimeStatus {
    @Volatile var running = false
    @Volatile var frames = 0L
    @Volatile var score = 0.0
    @Volatile var message = "Parado"
}

class MotionService : LifecycleService() {
    private val handler = Handler(Looper.getMainLooper())
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private lateinit var settings: AppSettings
    private lateinit var state: ScreenState
    private lateinit var keyguard: DeviceKeyguard
    private lateinit var power: PowerManager
    private lateinit var cpuLock: PowerManager.WakeLock
    private lateinit var displayLock: PowerManager.WakeLock
    private var provider: ProcessCameraProvider? = null
    private var mqtt: MqttBridge? = null
    private var started = false
    private var destroyed = false
    private var lastMotion: Long? = null
    private var lastCpuRefresh = 0L
    private var lastFrameAt = Long.MIN_VALUE
    private val detector = MotionDetector()
    private val tick = object : Runnable {
        override fun run() {
            if (destroyed || !started) return
            val now = SystemClock.elapsedRealtime()
            state.syncInteractive(power.isInteractive, now)
            action(state.tick(now))
            // Camera processing must keep running while the display sleeps. Bounded lock, released on stop.
            if (!cpuLock.isHeld || now - lastCpuRefresh >= 5 * 60 * 1000L) {
                cpuLock.acquire(10 * 60 * 1000L)
                lastCpuRefresh = now
            }
            publishState(now)
            handler.postDelayed(this, 1000)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        keyguard = DeviceKeyguard(this, settings)
        power = getSystemService(PowerManager::class.java)
        cpuLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wakeupjh:camera").apply { setReferenceCounted(false) }
        displayLock = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "wakeupjh:display").apply { setReferenceCounted(false) }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!settings.enabled || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            keyguard.restore()
            stopSelf(); return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("motion", "Deteção de movimento", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, "motion").setSmallIcon(R.drawable.ic_motion)
            .setContentTitle("Wake-up JH ativo").setContentText("Câmara frontal: análise local de movimento. Toque para parar/configurar.")
            .setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            else startForeground(1, notification)
        } catch (_: RuntimeException) {
            RuntimeStatus.message = "O Android impediu o início da câmara. Abra a app e inicie manualmente."
            stopSelf(); return START_NOT_STICKY
        }
        if (keyguard.prepare() == KeyguardPolicy.Mode.BLOCKED) {
            RuntimeStatus.message = "Não é possível desativar o bloqueio. Retire PIN/padrão/password nas definições Android e volte a ativar."
            settings.enabled = false
            stopSelf(); return START_NOT_STICKY
        }
        if (started) return START_STICKY
        started = true
        RuntimeStatus.running = true
        RuntimeStatus.frames = 0
        state = ScreenState(settings.idleSeconds * 1000L, settings.wakePercent / 100.0, settings.keepPercent / 100.0)
        state.syncInteractive(power.isInteractive, SystemClock.elapsedRealtime())
        if (power.isInteractive) holdDisplay()
        if (settings.mqttEnabled) {
            mqtt = MqttBridge(settings) { on -> handler.post {
                if (!destroyed) { action(state.command(on, SystemClock.elapsedRealtime())); publishState(SystemClock.elapsedRealtime()) }
            } }.also { it.start() }
        }
        handler.post(tick)
        openCamera()
        return START_STICKY
    }
    private fun openCamera() {
        RuntimeStatus.message = "A abrir câmara frontal…"
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (destroyed) return@addListener
            try {
                val p = future.get()
                provider = p
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(320, 240), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(analysisExecutor) { image -> analyze(image) }
                val camera = p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                camera.cameraInfo.cameraState.observe(this) { cameraState ->
                    if (cameraState.error != null) RuntimeStatus.message = "Câmara indisponível; verifique permissões e reinicie a deteção."
                }
                RuntimeStatus.message = "Câmara ativa; valide com ecrã apagado."
            } catch (_: Exception) {
                RuntimeStatus.message = "Falha ao abrir câmara frontal. Pare e inicie novamente."
            }
        }, ContextCompat.getMainExecutor(this))
    }
    private fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (lastFrameAt != Long.MIN_VALUE && now - lastFrameAt < 1000) return
            lastFrameAt = now
            val plane = image.planes[0]
            val buffer = plane.buffer
            val origin = buffer.position()
            val frame = ByteArray(32 * 24)
            for (y in 0 until 24) for (x in 0 until 32) {
                val row = y * image.height / 24
                val col = x * image.width / 32
                frame[y * 32 + x] = buffer.get(origin + row * plane.rowStride + col * plane.pixelStride)
            }
            val score = detector.score(frame)
            handler.post {
                if (destroyed) return@post
                RuntimeStatus.frames++
                if (score != null) {
                    RuntimeStatus.score = score
                    state.syncInteractive(power.isInteractive, now)
                    if (score >= settings.keepPercent / 100.0) lastMotion = now
                    val result = state.motion(score, now)
                    action(result)
                    if (result == ScreenState.Action.NONE && state.screenOn && score >= settings.keepPercent / 100.0) holdDisplay()
                    publishState(now)
                }
            }
        } catch (_: Exception) { RuntimeStatus.message = "Falha ao analisar frame da câmara." }
        finally { image.close() }
    }
    private fun holdDisplay() { displayLock.acquire(settings.idleSeconds * 1000L + 2000L) }
    private fun action(action: ScreenState.Action) {
        when (action) {
            ScreenState.Action.WAKE -> {
                if (keyguard.prepare() == KeyguardPolicy.Mode.BLOCKED) { stopForKeyguard(); return }
                try { holdDisplay(); keyguard.dismissIfNeeded() }
                catch (_: SecurityException) { RuntimeStatus.message = "O Android bloqueou o despertar do ecrã." }
            }
            ScreenState.Action.SLEEP -> {
                if (displayLock.isHeld) displayLock.release()
                if (!keyguard.screenOff()) stopForKeyguard()
            }
            ScreenState.Action.NONE -> Unit
        }
    }
    private fun stopForKeyguard() {
        RuntimeStatus.message = "Deteção parada: não foi possível apagar sem bloqueio. Verifique administrador, PIN e opção de keyguard."
        settings.enabled = false
        stopSelf()
    }
    private fun publishState(now: Long) { mqtt?.state(lastMotion?.let { now - it < 2000 } ?: false, power.isInteractive) }
    override fun onDestroy() {
        destroyed = true
        RuntimeStatus.running = false
        handler.removeCallbacksAndMessages(null)
        provider?.unbindAll()
        analysisExecutor.shutdownNow()
        mqtt?.close()
        if (::cpuLock.isInitialized && cpuLock.isHeld) cpuLock.release()
        if (::displayLock.isInitialized && displayLock.isHeld) displayLock.release()
        if (::keyguard.isInitialized && !keyguard.restore()) RuntimeStatus.message = "Não foi possível repor o keyguard; volte a abrir a app como Device Owner."
        super.onDestroy()
    }
}
