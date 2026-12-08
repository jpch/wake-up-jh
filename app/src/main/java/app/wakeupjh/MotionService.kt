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
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import android.util.Range
import java.util.concurrent.Executors

object RuntimeStatus {
    @Volatile var running = false
    @Volatile var frames = 0L
    @Volatile var score = 0.0
    @Volatile var message = "Parado"
    /** Settings is in the foreground: it owns the camera for calibration; background detection pauses. */
    @Volatile var settingsOpen = false
        set(value) {
            field = value
            settingsOpenListener?.invoke()
        }
    /** Called (on the caller's thread) whenever [settingsOpen] changes, so the service can hand over the microphone at once. */
    @Volatile var settingsOpenListener: (() -> Unit)? = null
    /**
     * L-5: true once the service has stopped its own sound detector because settings is open (or has no detector to
     * stop). The settings debug opens the microphone only when this is true, so the two never overlap.
     */
    @Volatile var serviceMicReleased = true // true while no service runs
    @Volatile var soundActive = false
    @Volatile var soundMessage = ""
    @Volatile var soundDbfs = AudioLevel.SILENCE_DBFS
    @Volatile var streamActive = false
    @Volatile var streamMessage = ""
    /** Result of the last boot launch of the chosen app, in memory only (lost when the process dies). */
    @Volatile var bootLaunch = BootLaunchResult.NOT_ATTEMPTED
}

enum class BootLaunchResult { NOT_ATTEMPTED, REQUESTED, FAILED }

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
    private var cameraReady = false
    private var started = false
    private var destroyed = false
    private var lastFrameAt = Long.MIN_VALUE
    private var detector = MotionDetector()
    private var sound: SoundDetector? = null
    /** Whether this service run may use the microphone (permission and foreground type), kept to resume after settings closes. */
    private var micAllowed = false
    private var soundPausedBySettings = false
    /** Sound preferences cached per service run (the service is restarted when settings change), not read from the encrypted prefs every tick. */
    private var soundEnabled = false
    private var soundSensitivity = AudioLevel.DEFAULT_SENSITIVITY
    private var lastLoudAt = Long.MIN_VALUE
    private var rtsp: RtspServer? = null
    private var streamEncoder: StreamEncoder? = null
    private var foregroundType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
    private var bound: Array<UseCase> = emptyArray()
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
            if (keyguard.isKeyguardLocked || (!settings.idleScreenOff && !power.isInteractive) || !cameraReady || RuntimeStatus.settingsOpen) {
                overlay.hide()
                if (settings.idleScreenOff) screenOffTimeout.restoreIfNeeded()
                if (!settings.idleScreenOff || keyguard.isKeyguardLocked || RuntimeStatus.settingsOpen) action(state.command(true, now))
            } else action(state.tick(now))
            applyDisplayLock()
            keepOn.tick(now)
            rtsp?.paused = RuntimeStatus.settingsOpen
            syncSoundWithSettings()
            handler.postDelayed(this, 1000)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        RuntimeStatus.settingsOpenListener = {
            // Settings opened or closed: hand the microphone over now instead of at the next 1 s tick.
            handler.post { if (!destroyed && started) syncSoundWithSettings() }
        }
        settings.purgeRemovedBrokerSettings()
        settings.migrateLegacyThresholds()
        screenOffTimeout = ScreenOffTimeout.from(this, settings)
        screenOffTimeout.restoreIfNeeded()
        keyguard = getSystemService(KeyguardManager::class.java)
        overlay = BlackOverlay(this) {
            if (started && !destroyed) {
                action(state.command(true, SystemClock.elapsedRealtime()))
                applyDisplayLock()
                keepOn.tick(SystemClock.elapsedRealtime())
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
        soundEnabled = settings.soundEnabled
        soundSensitivity = settings.soundSensitivity
        if (!LegacyAdminCleanup.run(this, settings) || !idleReady() || !settings.enabled || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("motion", "Deteção de movimento", NotificationManager.IMPORTANCE_LOW))
        if (started) {
            // Repeated start requests must still satisfy startForegroundService's contract.
            try {
                if (Build.VERSION.SDK_INT >= 30) startForeground(1, notification(RuntimeStatus.streamActive), foregroundType)
                else startForeground(1, notification(RuntimeStatus.streamActive))
            } catch (_: RuntimeException) { /* already foreground with this type */ }
            reconcileSoundOnRepeatedStart()
            return START_STICKY
        }
        val wantMic = soundEnabled && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        var micAllowed = wantMic
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                if (wantMic) {
                    // Android 14+: the microphone type is only allowed while the app is visible (not after boot).
                    foregroundType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    try { startForeground(1, notification(false), foregroundType) }
                    catch (_: RuntimeException) {
                        micAllowed = false
                        foregroundType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        startForeground(1, notification(false), foregroundType)
                    }
                } else startForeground(1, notification(false), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            } else startForeground(1, notification(false))
        } catch (_: RuntimeException) {
            RuntimeStatus.message = "O Android impediu o início da câmara. Abra a app e inicie manualmente."
            stopSelf(); return START_NOT_STICKY
        }
        started = true
        RuntimeStatus.running = true
        RuntimeStatus.serviceMicReleased = false
        RuntimeStatus.frames = 0
        state = ScreenState(settings.idleSeconds * 1000L, Sensitivity.wakeThreshold(settings.sensitivity), Sensitivity.keepThreshold(settings.sensitivity))
        state.command(true, SystemClock.elapsedRealtime())
        keepOn.start(SystemClock.elapsedRealtime())
        handler.post(tick)
        startSound(micAllowed)
        updateReleasedFlag()
        startStream()
        openCamera()
        return START_STICKY
    }
    private fun cameraName() = if (settings.camera == AppSettings.CAMERA_BACK) "traseira" else "frontal"
    private fun notification(stream: Boolean) = NotificationCompat.Builder(this, "motion").setSmallIcon(R.drawable.ic_motion)
        .setContentTitle(if (stream) "Motion Wake ativo · stream RTSP ligado" else "Motion Wake ativo")
        .setContentText(
            "Câmara ${cameraName()}: análise local" + (if (RuntimeStatus.soundActive) " e nível de som" else "") +
                (if (stream) ". Stream RTSP ativo na porta ${RtspProtocol.PORT}." else ". Toque para parar/configurar."))
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setOngoing(true).build()
    private fun updateNotification() {
        if (destroyed) return
        getSystemService(NotificationManager::class.java).notify(1, notification(RuntimeStatus.streamActive))
    }
    /**
     * Settings runs its own live level display on the microphone, so this detector stops while settings is open
     * (the camera works the same way) and resumes when it closes. Never two readers at once.
     */
    private fun syncSoundWithSettings() {
        when (SoundHandOff.next(RuntimeStatus.settingsOpen, soundEnabled, sound != null, soundPausedBySettings, micAllowed)) {
            SoundHandOff.Action.NONE -> Unit
            SoundHandOff.Action.PAUSE -> {
                stopOwnSound()
                soundPausedBySettings = true
                RuntimeStatus.soundMessage = "Em pausa enquanto as definições estão abertas."
                updateNotification()
            }
            SoundHandOff.Action.RESUME -> {
                soundPausedBySettings = false
                // The microphone type may be missing if sound was switched on while settings was open; settings is visible now.
                if (!micAllowed) micAllowed = ensureMicrophoneForegroundType()
                startSound(micAllowed)
            }
            else -> Unit
        }
        updateReleasedFlag()
    }

    /**
     * L-4: repeated start requests re-read the sound preference (top of [onStartCommand]). A running detector is stopped
     * when sound was switched off or the microphone is no longer allowed; a wanted detector is started when settings is closed.
     */
    private fun reconcileSoundOnRepeatedStart() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!soundEnabled) micAllowed = false
        else if (granted && !micAllowed && !RuntimeStatus.settingsOpen) micAllowed = ensureMicrophoneForegroundType()
        when (SoundHandOff.reconcile(soundEnabled, micAllowed, sound != null, RuntimeStatus.settingsOpen, soundPausedBySettings)) {
            SoundHandOff.Action.STOP -> {
                stopOwnSound()
                soundPausedBySettings = false
                if (!soundEnabled) RuntimeStatus.soundMessage = ""
                updateNotification()
            }
            SoundHandOff.Action.START -> startSound(true)
            else -> Unit
        }
        // Sound switched on while settings is open: the service stays off the microphone and resumes when settings closes.
        if (soundEnabled && granted && RuntimeStatus.settingsOpen && sound == null) soundPausedBySettings = true
        updateReleasedFlag()
    }

    /** Adds the microphone foreground-service type if it is missing. Returns false when Android refuses it. */
    private fun ensureMicrophoneForegroundType(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return true
        if (foregroundType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) return true
        return try {
            startForeground(1, notification(RuntimeStatus.streamActive), foregroundType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            foregroundType = foregroundType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            true
        } catch (_: RuntimeException) { false }
    }

    private fun stopOwnSound() {
        sound?.stop(); sound = null
        RuntimeStatus.soundActive = false
        RuntimeStatus.soundDbfs = AudioLevel.SILENCE_DBFS
    }

    /** Settings may use the microphone only when the service is not running or holds no detector while settings is open. */
    private fun updateReleasedFlag() {
        RuntimeStatus.serviceMicReleased = RuntimeStatus.settingsOpen && sound == null
    }
    private fun startSound(allowed: Boolean) {
        micAllowed = allowed
        RuntimeStatus.soundActive = false
        RuntimeStatus.soundDbfs = AudioLevel.SILENCE_DBFS
        RuntimeStatus.soundMessage = ""
        if (!soundEnabled) return
        if (SoundHandOff.deferStart(RuntimeStatus.settingsOpen, soundEnabled)) {
            // Settings owns the microphone for its live level display; resume when it closes.
            soundPausedBySettings = true
            RuntimeStatus.soundMessage = "Em pausa enquanto as definições estão abertas."
            return
        }
        if (!allowed) { RuntimeStatus.soundMessage = "Microfone indisponível: o Android só o permite depois de abrir a app (por exemplo após reiniciar)."; return }
        val detector = SoundDetector(soundSensitivity) { level, loud ->
            RuntimeStatus.soundDbfs = level
            if (loud) handler.post { onLoudSound() }
        }
        if (detector.start()) { sound = detector; RuntimeStatus.soundActive = true; updateNotification() }
        else RuntimeStatus.soundMessage = "Microfone indisponível ou ocupado; deteção por som desligada."
    }
    /** A loud sound counts as motion. */
    private fun onLoudSound() {
        if (destroyed || !started || RuntimeStatus.settingsOpen) return
        val now = SystemClock.elapsedRealtime()
        if (lastLoudAt != Long.MIN_VALUE && now - lastLoudAt < 1000) return
        lastLoudAt = now
        if (keyguard.isKeyguardLocked || (!settings.idleScreenOff && !power.isInteractive)) return
        action(state.motion(1.0, now))
        applyDisplayLock()
        keepOn.tick(now)
    }
    private fun startStream() {
        RuntimeStatus.streamActive = false
        RuntimeStatus.streamMessage = ""
        if (!settings.streamEnabled) return
        val user = settings.streamUser
        val password = settings.streamPassword
        if (!StreamCredentials.valid(user, password)) { RuntimeStatus.streamMessage = "Stream recusado: defina utilizador e palavra-passe."; return }
        if (Build.VERSION.SDK_INT >= 37 && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            RuntimeStatus.streamMessage = "Stream recusado: permita o acesso à rede local."; return
        }
        val server = RtspServer(RtspAuth(user!!, password!!), onStopped = { handler.post { onStreamStopped() } }) { streamEncoder?.requestKeyFrame() }
        if (!server.start()) { RuntimeStatus.streamMessage = "Stream indisponível: porta ${RtspProtocol.PORT} ocupada."; return }
        rtsp = server
        streamEncoder = StreamEncoder(server, ContextCompat.getMainExecutor(this))
        RuntimeStatus.streamActive = true
        RuntimeStatus.streamMessage = "Stream ativo."
        updateNotification()
    }
    /** The listener died on its own (not by us): show it instead of keeping a "stream on" notification. */
    private fun onStreamStopped() {
        if (destroyed || !RuntimeStatus.streamActive) return
        stopStream()
        RuntimeStatus.streamMessage = "Stream parou: o servidor RTSP terminou. Volte a ativar o stream."
        updateNotification()
    }
    private fun stopStream() {
        streamEncoder?.stop(); streamEncoder = null
        rtsp?.stop(); rtsp = null
        RuntimeStatus.streamActive = false
    }
    private fun openCamera() {
        RuntimeStatus.message = "A abrir câmara ${cameraName()}…"
        if (RuntimeStatus.settingsOpen) {
            // Settings owns the camera for calibration; binding now would take it away. Try again shortly.
            cameraReady = false
            RuntimeStatus.message = "Deteção em pausa enquanto as definições estão abertas."
            handler.postDelayed({ if (!destroyed && started) openCamera() }, 1000)
            return
        }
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
                unbindOwn()
                bound = useCases(analysis, fixedRate = true)
                val camera = try { p.bindToLifecycle(this, selector(p), *bound) }
                catch (_: IllegalArgumentException) {
                    // Some cameras cannot stream at exactly 15 fps with analysis: use the camera's own rate.
                    bound = useCases(analysis, fixedRate = false)
                    p.bindToLifecycle(this, selector(p), *bound)
                }
                camera.cameraInfo.cameraState.observe(this) { cameraState ->
                    cameraReady = cameraState.type == androidx.camera.core.CameraState.Type.OPEN && cameraState.error == null
                    if (cameraState.error != null) RuntimeStatus.message = "Deteção em pausa: câmara ocupada ou indisponível; retoma automaticamente quando possível."
                    else if (cameraState.type == androidx.camera.core.CameraState.Type.OPEN) RuntimeStatus.message =
                        if (settings.idleScreenOff) "Câmara ativa; movimento acende o ecrã."
                        else "Câmara ativa; movimento e toque retiram o ecrã preto."
                }
                RuntimeStatus.message = "A aguardar câmara ${cameraName()} (pode estar noutra app)."
            } catch (_: Exception) {
                cameraReady = false
                RuntimeStatus.message = "Deteção em pausa: câmara indisponível; nova tentativa automática."
                unbindOwn()
                handler.postDelayed({ if (!destroyed && started) openCamera() }, 3000)
            }
        }, ContextCompat.getMainExecutor(this))
    }
    /** Analysis, plus a Preview feeding the hardware H.264 encoder when the stream is on (same camera binding). */
    private fun useCases(analysis: ImageAnalysis, fixedRate: Boolean): Array<UseCase> {
        val encoder = streamEncoder ?: return arrayOf(analysis)
        val builder = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(StreamEncoder.WIDTH, StreamEncoder.HEIGHT), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
        if (fixedRate) builder.setTargetFrameRate(Range(StreamEncoder.FPS, StreamEncoder.FPS))
        return arrayOf(analysis, builder.build().also { it.surfaceProvider = encoder.surfaceProvider })
    }
    /** Only this service's use cases: settings may hold its own calibration preview at the same time. */
    private fun unbindOwn() {
        if (bound.isNotEmpty()) provider?.unbind(*bound)
        bound = emptyArray()
    }
    private fun selector(p: ProcessCameraProvider): CameraSelector {
        val back = p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        val front = p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        return if ((settings.camera == AppSettings.CAMERA_BACK && back) || !front) CameraSelector.DEFAULT_BACK_CAMERA
        else CameraSelector.DEFAULT_FRONT_CAMERA
    }
    private fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (lastFrameAt != Long.MIN_VALUE && now - lastFrameAt < 1000) return
            if (lastFrameAt != Long.MIN_VALUE && now - lastFrameAt > 5000) detector = MotionDetector()
            lastFrameAt = now
            val frame = LumaGrid.sample(image)
            val score = detector.score(frame)
            handler.post {
                if (destroyed) return@post
                RuntimeStatus.frames++
                if (score != null) {
                    RuntimeStatus.score = score
                    if (RuntimeStatus.settingsOpen) return@post
                    if (keyguard.isKeyguardLocked || (!settings.idleScreenOff && !power.isInteractive)) return@post
                    val result = state.motion(score, now)
                    action(result)
                    applyDisplayLock()
                    keepOn.tick(now)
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

    private fun shortenTimeout() {
        if (!screenOffTimeout.shorten()) {
            RuntimeStatus.message = "Não foi possível encurtar o tempo até o ecrã apagar. Verifique modificar definições do sistema."
        }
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
                        if (!mayTurnDisplayOff()) {
                            overlay.hide()
                            screenOffTimeout.restoreIfNeeded()
                        } else if (Settings.canDrawOverlays(this)) {
                            // Fade to an opaque cover without keep-screen-on, then let the display turn off.
                            // A fully covered app (e.g. a live camera stream) stops holding the display on.
                            overlay.show(keepScreenOn = false) { if (!state.screenOn && mayTurnDisplayOff()) shortenTimeout() }
                        } else {
                            overlay.hide()
                            shortenTimeout()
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
    override fun onDestroy() {
        destroyed = true
        RuntimeStatus.settingsOpenListener = null
        RuntimeStatus.serviceMicReleased = true
        RuntimeStatus.running = false
        handler.removeCallbacksAndMessages(null)
        unbindOwn()
        analysisExecutor.shutdownNow()
        sound?.stop(); sound = null
        RuntimeStatus.soundActive = false
        stopStream()
        try { if (::overlay.isInitialized) overlay.close() }
        finally {
            if (::screenOffTimeout.isInitialized) screenOffTimeout.restoreIfNeeded()
            if (::keepOn.isInitialized) keepOn.stop()
        }
        super.onDestroy()
    }

    companion object {
    }
}
