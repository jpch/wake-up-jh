package app.wakeupjh

import android.Manifest
import android.app.KeyguardManager
import android.provider.Settings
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
    private lateinit var overlay: BlackOverlay
    private lateinit var keepOn: KeepOnPolicy
    private lateinit var screenOffTimeout: ScreenOffTimeout
    private lateinit var keyguard: KeyguardManager
    private lateinit var power: PowerManager
    private lateinit var cpuLock: PowerManager.WakeLock
    private lateinit var displayLock: PowerManager.WakeLock
    private var provider: ProcessCameraProvider? = null
    private var mqtt: MqttBridge? = null
    private var cameraReady = false
    private var started = false
    private var destroyed = false
    private var lastMotion: Long? = null
    private var lastFrameAt = Long.MIN_VALUE
    private var detector = MotionDetector()
    private val tick = object : Runnable {
        override fun run() {
            if (destroyed || !started) return
            val now = SystemClock.elapsedRealtime()
            if (!idleReady()) {
                RuntimeStatus.message = if (settings.idleScreenOff)
                    "Permissão de modificar definições do sistema retirada; deteção parada."
                else "Permissão de sobreposição retirada; deteção parada."
                settings.enabled = false
                stopSelf(); return
            }
            // Respect power-button/PIN/system locks. Never attempt to dismiss or bypass them.
            if (keyguard.isKeyguardLocked || (!settings.idleScreenOff && !power.isInteractive) || !cameraReady) {
                overlay.hide()
                if (settings.idleScreenOff) screenOffTimeout.restoreIfNeeded()
                if (!settings.idleScreenOff || keyguard.isKeyguardLocked) action(state.command(true, now))
            } else action(state.tick(now))
            applyDisplayLock()
            keepOn.tick(now)
            publishState(now)
            handler.postDelayed(this, 1000)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        screenOffTimeout = ScreenOffTimeout.from(this, settings)
        screenOffTimeout.restoreIfNeeded()
        keyguard = getSystemService(KeyguardManager::class.java)
        overlay = BlackOverlay(this) {
            if (started && !destroyed) {
                action(state.command(true, SystemClock.elapsedRealtime()))
                applyDisplayLock()
                keepOn.tick(SystemClock.elapsedRealtime())
                publishState(SystemClock.elapsedRealtime())
            }
        }
        power = getSystemService(PowerManager::class.java)
        cpuLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wakeupjh:camera").apply { setReferenceCounted(false) }
        displayLock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "wakeupjh:display",
        ).apply { setReferenceCounted(false) }
        fun adapter(lock: PowerManager.WakeLock) = object : KeepOnPolicy.Lock {
            override val held get() = lock.isHeld
            override fun acquire(timeout: Long) { lock.acquire(timeout) }
            override fun release() { lock.release() }
        }
        keepOn = KeepOnPolicy(adapter(displayLock), adapter(cpuLock))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!LegacyAdminCleanup.run(this, settings) || !idleReady() || !settings.enabled || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("motion", "Deteção de movimento", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, "motion").setSmallIcon(R.drawable.ic_motion)
            .setContentTitle("Motion Wake ativo").setContentText("Câmara frontal: análise local de movimento. Toque para parar/configurar.")
            .setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            else startForeground(1, notification)
        } catch (_: RuntimeException) {
            RuntimeStatus.message = "O Android impediu o início da câmara. Abra a app e inicie manualmente."
            stopSelf(); return START_NOT_STICKY
        }
        if (started) return START_STICKY
        started = true
        RuntimeStatus.running = true
        RuntimeStatus.frames = 0
        state = ScreenState(settings.idleSeconds * 1000L, settings.wakePercent / 100.0, settings.keepPercent / 100.0)
        state.command(true, SystemClock.elapsedRealtime())
        keepOn.start(SystemClock.elapsedRealtime())
        if (settings.mqttEnabled) {
            mqtt = MqttBridge(settings) { on -> handler.post {
                if (!destroyed && !keyguard.isKeyguardLocked && (power.isInteractive || settings.idleScreenOff)) {
                    action(state.command(on, SystemClock.elapsedRealtime()))
                    applyDisplayLock()
                    keepOn.tick(SystemClock.elapsedRealtime())
                    publishState(SystemClock.elapsedRealtime())
                }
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
                    cameraReady = cameraState.type == androidx.camera.core.CameraState.Type.OPEN && cameraState.error == null
                    if (cameraState.error != null) RuntimeStatus.message = "Deteção em pausa: câmara ocupada ou indisponível; retoma automaticamente quando possível."
                    else if (cameraState.type == androidx.camera.core.CameraState.Type.OPEN) RuntimeStatus.message =
                        if (settings.idleScreenOff) "Câmara ativa; movimento acende o ecrã."
                        else "Câmara ativa; movimento e toque retiram o ecrã preto."
                }
                RuntimeStatus.message = "A aguardar câmara frontal (pode estar noutra app)."
            } catch (_: Exception) {
                cameraReady = false
                RuntimeStatus.message = "Deteção em pausa: câmara indisponível; nova tentativa automática."
                provider?.unbindAll()
                handler.postDelayed({ if (!destroyed && started) openCamera() }, 3000)
            }
        }, ContextCompat.getMainExecutor(this))
    }
    private fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (lastFrameAt != Long.MIN_VALUE && now - lastFrameAt < 1000) return
            if (lastFrameAt != Long.MIN_VALUE && now - lastFrameAt > 5000) detector = MotionDetector()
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
                    if (keyguard.isKeyguardLocked || (!settings.idleScreenOff && !power.isInteractive)) return@post
                    if (score >= settings.keepPercent / 100.0) lastMotion = now
                    val result = state.motion(score, now)
                    action(result)
                    applyDisplayLock()
                    keepOn.tick(now)
                    publishState(now)
                }
            }
        } catch (_: Exception) { RuntimeStatus.message = "Falha ao analisar frame da câmara." }
        finally { image.close() }
    }
    private fun idleReady(): Boolean =
        if (settings.idleScreenOff) Settings.System.canWrite(this) else Settings.canDrawOverlays(this)

    private fun applyDisplayLock() {
        keepOn.holdDisplay = !settings.idleScreenOff || state.screenOn || keyguard.isKeyguardLocked
    }

    private fun mayTurnDisplayOff() = !keyguard.isKeyguardSecure && !keyguard.isKeyguardLocked

    private fun action(action: ScreenState.Action) {
        try {
            when (action) {
                ScreenState.Action.WAKE -> {
                    overlay.hide()
                    if (settings.idleScreenOff) screenOffTimeout.restoreIfNeeded()
                }
                ScreenState.Action.SLEEP -> {
                    if (settings.idleScreenOff) {
                        overlay.hide()
                        if (mayTurnDisplayOff()) {
                            if (!screenOffTimeout.shorten()) {
                                RuntimeStatus.message = "Não foi possível encurtar o tempo até o ecrã apagar. Verifique modificar definições do sistema."
                            }
                        } else {
                            screenOffTimeout.restoreIfNeeded()
                        }
                    } else overlay.show()
                }
                ScreenState.Action.NONE -> Unit
            }
        } catch (_: RuntimeException) {
            RuntimeStatus.message = "Não foi possível mostrar o ecrã preto. Verifique Mostrar sobre outras apps."
            settings.enabled = false
            stopSelf()
        }
    }
    private fun publishState(now: Long) {
        mqtt?.state(lastMotion?.let { now - it < 2000 } ?: false, power.isInteractive && !overlay.visible)
    }
    override fun onDestroy() {
        destroyed = true
        RuntimeStatus.running = false
        handler.removeCallbacksAndMessages(null)
        provider?.unbindAll()
        analysisExecutor.shutdownNow()
        mqtt?.close()
        try { if (::overlay.isInitialized) overlay.close() }
        finally {
            if (::screenOffTimeout.isInitialized) screenOffTimeout.restoreIfNeeded()
            if (::keepOn.isInitialized) keepOn.stop()
        }
        super.onDestroy()
    }
}
