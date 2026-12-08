package app.wakeupjh

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.util.concurrent.Executors

/**
 * Preferences-style list: each row has a title and a grey line with the current value, and opens
 * a dialog on tap. The calibration preview lives only here, never over other apps.
 */
class SettingsActivity : Activity(), LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private lateinit var settings: AppSettings
    private lateinit var keyguard: KeyguardManager
    private lateinit var contentLayout: LinearLayout
    private lateinit var status: TextView
    private lateinit var previewView: PreviewView
    private lateinit var liveMotion: TextView
    private lateinit var soundLive: TextView
    private lateinit var soundMeter: ProgressBar
    /** Sound debug: own detector while this screen is resumed. The level stays in these two fields only. */
    private var soundDebug: SoundDetector? = null
    @Volatile private var soundDebugDbfs = AudioLevel.SILENCE_DBFS
    @Volatile private var soundDebugAt: Long? = null
    private var soundDebugFailed = false
    /** When the debug first found the service still holding the microphone (bounded wait, L-5). */
    private var waitingForReleaseSince: Long? = null
    private var releaseTimedOut = false
    /** Sound preferences cached while this screen is resumed (read from the encrypted prefs on resume and when changed). */
    private var soundEnabledCached = false
    private var soundSensitivityCached = AudioLevel.DEFAULT_SENSITIVITY
    /** Status of the stored "open another app" choice, including the certificate pin. */
    private var launchStatus = LaunchStatus.NONE
    /** Cached result of validating the stored "open another app" package, refreshed on resume and after changes. */
    private var launchTarget: String? = null
    private var launchLabel: String? = null
    private val refreshers = mutableListOf<() -> Unit>()
    private val random = java.security.SecureRandom()
    /** Non-stream settings changed while this screen was open: the service restarts once, when leaving. */
    private var restartPending = false
    private val handler = Handler(Looper.getMainLooper())
    private val calibrationExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var calibration: Array<UseCase> = emptyArray()
    @Volatile private var calibrationScore: Double? = null
    private var calibrationDetector = MotionDetector()
    private var lastCalibrationAt = 0L
    /** This tablet's LAN address for the URL shown; read on resume, never stored. */
    private var tabletAddress: String? = null
    private val soundRefresh = object : Runnable {
        override fun run() { updateSoundDebug(); handler.postDelayed(this, 200) }
    }
    private val refresh = object : Runnable {
        override fun run() {
            status.text = "${if (RuntimeStatus.running) "Em execução" else "Parado"} · ${RuntimeStatus.message}"
            val score = calibrationScore
            liveMotion.text = if (score == null) "Pré-visualização inativa (conceda a câmara)." else
                "Movimento agora: ${"%.1f".format(score * 100)}% · acende a partir de ${"%.1f".format(Sensitivity.wakeThreshold(settings.sensitivity) * 100)}%" +
                    if (score >= Sensitivity.wakeThreshold(settings.sensitivity)) " · ACENDERIA" else ""
            refreshers.forEach { it() }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        settings = AppSettings(this)
        settings.purgeRemovedBrokerSettings()
        settings.migrateLegacyThresholds()
        keyguard = getSystemService(KeyguardManager::class.java)
        refreshSoundCache()
        refreshLaunchTarget()
        contentLayout = LinearLayout(this).apply { filterTouchesWhenObscured = true; orientation = LinearLayout.VERTICAL; setPadding(0, dp(24), 0, dp(32)) }
        setContentView(ScrollView(this).apply { filterTouchesWhenObscured = true; addView(contentLayout) })
        LegacyAdminCleanup.run(this, settings)
        text("Motion Wake · 0.1.8", 24f, Color.BLACK)
        text("Análise local da câmara (e, se ativado, do nível de som), sem gravar imagens nem áudio. Sem movimento, o ecrã fica preto ou desligado. Não bloqueia nada e só abre outra app se a escolher em «Arranque».", 14f)
        status = text("", 14f)

        section("Permissões")
        row("Mostrar sobre outras apps", { if (Settings.canDrawOverlays(this)) "Permitido" else "Por autorizar · necessário para o ecrã preto" }) { ManualPermissions.overlay(this) }
        row("Modificar definições do sistema", { if (Settings.System.canWrite(this)) "Permitido" else "Por autorizar · necessário para o ecrã desligado" }) { ManualPermissions.writeSettings(this) }
        row("Câmara e notificações", { if (granted(Manifest.permission.CAMERA)) "Câmara permitida" else "Por autorizar" }) { requestRuntimePermissions() }
        row("Microfone", { if (granted(Manifest.permission.RECORD_AUDIO)) "Permitido" else "Por autorizar · só para a deteção por som" }) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2) }
        if (Build.VERSION.SDK_INT >= 37) row("Rede local", { if (granted(Manifest.permission.ACCESS_LOCAL_NETWORK)) "Permitido" else "Por autorizar · só para o stream RTSP" }) { requestPermissions(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), 3) }
        row("Bateria: Sem restrições", { "Abre a ficha Android: Bateria > Sem restrições, se disponível" }) { ManualPermissions.battery(this) }
        row("Definições da app", { "Abre a ficha Android da Motion Wake" }) { ManualPermissions.details(this) }
        if (Build.VERSION.SDK_INT >= 33) note("Se o Android negar: Definições > Apps > Motion Wake > ⋮ > Permitir definições restritas (se disponível). Só o utilizador pode autorizar.")

        section("Deteção por câmara")
        switchRow("Ativar deteção", { if (RuntimeStatus.running) "Em execução" else "Parada" }, { settings.enabled }) { setDetection(it) }
        row("Câmara", { if (settings.camera == AppSettings.CAMERA_BACK) "Traseira" else "Frontal" }) { chooseCamera() }
        row("Sensibilidade", { sensitivitySummary(settings.sensitivity) }) {
            slider("Sensibilidade da câmara", settings.sensitivity, ::sensitivitySummary) { settings.sensitivity = it; applyChanges() }
        }
        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE // Drawn in this secure window.
            scaleType = PreviewView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }
        contentLayout.addView(previewView, LinearLayout.LayoutParams(dp(240), dp(180)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(4) })
        liveMotion = text("", 14f)
        note("Pré-visualização só para calibrar, apenas neste ecrã. Enquanto as definições estão abertas, a deteção em segundo plano e a imagem do stream ficam em pausa.")
        row("Parar já", { "Desliga a deteção e liberta câmara, microfone e rede" }) {
            settings.enabled = false
            stopService(Intent(this, MotionService::class.java))
        }

        section("Deteção por som")
        switchRow("Ativar deteção por som", { soundSummary() }, { soundEnabledCached }) { on ->
            if (on && !granted(Manifest.permission.RECORD_AUDIO)) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            settings.soundEnabled = on; refreshSoundCache(); applyChanges()
        }
        row("Sensibilidade do som", { soundSensitivitySummary(soundSensitivityCached) }) {
            slider("Sensibilidade do som", soundSensitivityCached, ::soundSensitivitySummary,
                live = { value -> soundDebugLine(value) }) { settings.soundSensitivity = it; refreshSoundCache(); applyChanges() }
        }
        soundMeter = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progress = 0 }
        contentLayout.addView(soundMeter, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(4) })
        soundLive = text("", 14f)
        note("Um som forte conta como movimento. Só o nível (dBFS) é calculado em memória: nunca grava, guarda nem envia áudio. Depois de reiniciar o tablet, o microfone só funciona após abrir a app (regra do Android 14+). O nível ao vivo acima só aparece com a deteção por som ligada e o microfone autorizado, enquanto estas definições estão abertas; a deteção em segundo plano fica em pausa para não usar o microfone duas vezes.")

        section("Ecrã")
        row("Repouso sem movimento", { if (settings.idleScreenOff) "Ecrã desligado" else "Ecrã preto" }) { chooseIdleMode() }
        row("Segundos sem movimento", { "${settings.idleSeconds} s" }) {
            input("Segundos sem movimento (5–3600)", settings.idleSeconds.toString(), number = true, password = false) { value ->
                val idle = value.toIntOrNull()
                if (idle == null || idle !in 5..3600) "Indique um valor entre 5 e 3600." else { settings.idleSeconds = idle; applyChanges(); null }
            }
        }
        note("O ecrã preto mantém o ecrã ligado, com uma camada preta e brilho mínimo. O ecrã desligado apaga mesmo o ecrã, encurtando o tempo até apagar nas definições do sistema e restaurando-o ao acordar; se Mostrar sobre outras apps estiver permitido, também tapa a app aberta. Serve para tablets sem bloqueio de ecrã. Não usa administrador do dispositivo. O Android pode manter barras, gestos e indicadores de privacidade por cima.")

        section("Arranque")
        switchRow("Arrancar automaticamente com o tablet", { if (settings.autoStartOnBoot) "Ligado · retoma a deteção depois de reiniciar ou atualizar" else "Desligado · inicie manualmente depois de reiniciar ou atualizar" }, { settings.autoStartOnBoot }) { settings.autoStartOnBoot = it }
        row("Abrir outra app depois do arranque", { launchSummary() }) { chooseLaunchApp() }
        row("Abrir agora (teste)", { "Abre já a app escolhida para confirmar que funciona" }) { testLaunch() }
        row("Permissão para abrir a app", { launchPermissionSummary() }) { if (launchNeedsOverlay()) ManualPermissions.overlay(this) }
        row("Última abertura no arranque", { bootLaunchSummary() }) { }
        note("Depois de reiniciar o tablet, com a opção acima ligada e a deteção ativa, a Motion Wake traz a app escolhida (por exemplo o Home Assistant) para a frente. Só acontece no arranque, nunca ao acender o ecrã nem ao atualizar a app. Desde o Android 10 o sistema só deixa abrir uma app a partir do arranque se «Mostrar sobre outras apps» estiver permitido (a mesma permissão do ecrã preto). Se o Android impedir, nada acontece. Pacotes do Home Assistant: io.homeassistant.companion.android ou io.homeassistant.companion.android.minimal.")

        section("Stream para o Home Assistant")
        switchRow("Ativar stream RTSP", { streamSummary() }, { settings.streamEnabled }) { setStream(it) }
        row("Utilizador", { settings.streamUser ?: "Não definido" }) {
            input("Utilizador (letras, números, . _ ~ -)", settings.streamUser ?: "", number = false, password = false) { value ->
                if (!StreamCredentials.validUser(value)) "1 a 32 caracteres: letras, números, . _ ~ -" else { settings.streamUser = value; applyChanges(affectsStream = true); null }
            }
        }
        row("Palavra-passe", { if (settings.streamPassword == null) "Não definida" else StreamCredentials.MASK }) {
            input("Palavra-passe (12–64: letras, números, . _ ~ -)", "", number = false, password = true,
                generate = { StreamCredentials.generatePassword(random) }) { value ->
                if (!StreamCredentials.validPassword(value, settings.streamUser)) "12 a 64 caracteres (letras, números, . _ ~ -), sem repetições, sequências, palavras comuns nem o utilizador. Use Gerar."
                else { settings.streamPassword = value; applyChanges(affectsStream = true); null }
            }
        }
        row("Endereço", { StreamCredentials.maskedUrl(settings.streamUser, tabletAddress ?: "TABLET_IP", RtspProtocol.PORT, RtspProtocol.PATH) }) { }
        note("H.264 1280×720 a 15 fps, porta ${RtspProtocol.PORT}, caminho ${RtspProtocol.PATH}. Só aceita clientes da rede local (endereços privados, por Wi-Fi ou Ethernet); autenticação Digest obrigatória; falhas repetidas bloqueiam o cliente temporariamente. O vídeo não é cifrado: use só numa rede de confiança. Com o stream ligado, a câmara transmite mesmo com o ecrã apagado. Enquanto estas definições estão abertas o stream fica em pausa (novos pedidos recebem 503).\n\ngo2rtc:\nstreams:\n  tablet: rtsp://user:pass@TABLET_IP:${RtspProtocol.PORT}${RtspProtocol.PATH}")
        note("Depois de iniciar, volte à app que pretende mostrar (ou use «Abrir outra app depois do arranque»). Num Android recente, poderá ter de iniciar manualmente após reiniciar o tablet.")
    }

    private fun dp(value: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    private fun error(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun text(value: String, size: Float = 16f, color: Int = Color.DKGRAY): TextView = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); setPadding(dp(16), dp(6), dp(16), dp(6)); contentLayout.addView(this)
    }
    private fun note(value: String) = text(value, 13f, Color.GRAY)
    private fun section(title: String) = TextView(this).apply {
        text = title; textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.rgb(0, 105, 92))
        setPadding(dp(16), dp(20), dp(16), dp(4)); contentLayout.addView(this)
    }
    private fun rowContainer(onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(10), dp(16), dp(10))
        val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        background = attrs.getDrawable(0); attrs.recycle()
        isClickable = true
        setOnClickListener { onClick() }
        contentLayout.addView(this)
    }
    private fun labels(parent: LinearLayout, title: String, summary: () -> String) {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(this).apply { text = title; textSize = 17f; setTextColor(Color.BLACK) })
        val grey = TextView(this).apply { textSize = 14f; setTextColor(Color.GRAY) }
        column.addView(grey)
        refreshers += { grey.text = summary() }
        grey.text = summary()
        parent.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }
    private fun row(title: String, summary: () -> String, onClick: () -> Unit) { labels(rowContainer(onClick), title, summary) }
    private fun switchRow(title: String, summary: () -> String, checked: () -> Boolean, onToggle: (Boolean) -> Unit) {
        lateinit var toggle: Switch
        val container = rowContainer { onToggle(!checked()); toggle.isChecked = checked() }
        labels(container, title, summary)
        toggle = Switch(this).apply { isChecked = checked(); isClickable = false; isFocusable = false }
        container.addView(toggle)
        refreshers += { if (toggle.isChecked != checked()) toggle.isChecked = checked() }
    }

    /** Dialog windows are separate windows: they need their own FLAG_SECURE. */
    private fun show(dialog: AlertDialog): AlertDialog {
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.decorView?.filterTouchesWhenObscured = true
        dialog.show()
        return dialog
    }
    private fun slider(title: String, value: Int, label: (Int) -> String, live: ((Int) -> String)? = null, onOk: (Int) -> Unit) {
        val caption = TextView(this).apply { textSize = 15f; setPadding(dp(24), dp(8), dp(24), 0); text = label(value) }
        val bar = SeekBar(this).apply {
            max = 100; progress = value; filterTouchesWhenObscured = true; setPadding(dp(24), dp(16), dp(24), dp(8))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) { caption.text = label(progress) }
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        val liveLine = live?.let { TextView(this).apply { textSize = 14f; setTextColor(Color.GRAY); setPadding(dp(24), dp(4), dp(24), dp(8)) } }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(caption); addView(bar); liveLine?.let { addView(it) } }
        val dialog = show(AlertDialog.Builder(this).setTitle(title).setView(body)
            .setPositiveButton("OK") { _, _ -> onOk(bar.progress) }.setNegativeButton("Cancelar", null).create())
        if (liveLine != null && live != null) {
            // Re-evaluated against the slider position while it moves, so the effect is visible before pressing OK.
            val tick = object : Runnable {
                override fun run() {
                    if (!dialog.isShowing) return
                    liveLine.text = live(bar.progress)
                    handler.postDelayed(this, 200)
                }
            }
            handler.post(tick)
        }
    }
    private fun choice(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        show(AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which -> dialog.dismiss(); onPick(which) }
            .setNegativeButton("Cancelar", null).create())
    }
    /** [onOk] returns an error message to keep the dialog open, or null when accepted. */
    private fun input(title: String, value: String, number: Boolean, password: Boolean, generate: (() -> String)? = null, onOk: (String) -> String?) {
        val field = EditText(this).apply {
            setText(value); isSingleLine = true; isSaveEnabled = false; filterTouchesWhenObscured = true
            inputType = when {
                number -> InputType.TYPE_CLASS_NUMBER
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val body = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
        val builder = AlertDialog.Builder(this).setTitle(title).setView(body)
            .setPositiveButton("OK", null).setNegativeButton("Cancelar", null)
        if (generate != null) builder.setNeutralButton("Gerar", null)
        val dialog = show(builder.create())
        if (generate != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            // Shown in clear once so it can be copied into go2rtc; everywhere else it stays masked.
            field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            field.setText(generate()); field.setSelection(field.text.length); field.error = null
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val problem = onOk(field.text.toString())
            if (problem == null) { field.setText(""); dialog.dismiss() } else field.error = problem
        }
    }

    private fun sensitivitySummary(value: Int) =
        "$value · acende com ${"%.1f".format(Sensitivity.wakeThreshold(value) * 100)}% da imagem alterada, mantém com ${"%.1f".format(Sensitivity.keepThreshold(value) * 100)}%"
    private fun soundSensitivitySummary(value: Int) = "$value · reage a partir de ${"%.0f".format(AudioLevel.thresholdDbfs(value))} dBFS"
    private fun soundSummary(): String = when {
        !soundEnabledCached -> "Desligada"
        RuntimeStatus.soundActive -> "Nível atual: ${"%.0f".format(RuntimeStatus.soundDbfs)} dBFS"
        RuntimeStatus.soundMessage.isNotEmpty() -> RuntimeStatus.soundMessage
        else -> "Ligada · ativa quando a deteção estiver em execução"
    }
    private fun streamSummary(): String = when {
        !settings.streamEnabled -> "Desligado"
        RuntimeStatus.streamMessage.isNotEmpty() -> RuntimeStatus.streamMessage
        else -> "Ligado · ativo quando a deteção estiver em execução"
    }

    private fun soundDebugLine(sensitivity: Int): String {
        val at = soundDebugAt
        return if (soundDebug == null || SoundDebug.isStale(at, SystemClock.elapsedRealtime())) "Som agora: a medir… (sem leitura)"
        else SoundDebug.format(SoundDebug.reading(soundDebugDbfs, sensitivity))
    }
    /** Decides every 200 ms whether the debug detector should hold the microphone, and refreshes the live line. */
    private fun updateSoundDebug() {
        // A detector whose capture thread ended on its own (microphone lost) is dropped and reported.
        soundDebug?.let { if (!it.isRunning) { it.stop(); soundDebug = null; soundDebugFailed = true } }
        var state = SoundDebug.plan(soundEnabledCached, granted(Manifest.permission.RECORD_AUDIO), RuntimeStatus.soundActive, soundDebugFailed)
        // L-5: never open the microphone until the service confirms it released its own detector; give up after a bound.
        if (state == SoundDebug.State.RUN) {
            val now = SystemClock.elapsedRealtime()
            // The bound starts when the debug first wants the microphone; later attempts do not restart it.
            val since = waitingForReleaseSince ?: now.also { waitingForReleaseSince = it }
            when (SoundHandOff.gate(RuntimeStatus.running, RuntimeStatus.serviceMicReleased, now - since)) {
                SoundHandOff.Gate.START -> { waitingForReleaseSince = null; releaseTimedOut = false }
                SoundHandOff.Gate.WAIT -> state = SoundDebug.State.WAITING_FOR_SERVICE
                SoundHandOff.Gate.TIMED_OUT -> { releaseTimedOut = true; state = SoundDebug.State.MICROPHONE_FAILED }
            }
        } else waitingForReleaseSince = null
        if (state == SoundDebug.State.RUN) { if (soundDebug == null) startSoundDebug() } else stopSoundDebug()
        val message = SoundDebug.message(if (soundDebugFailed && state == SoundDebug.State.RUN) SoundDebug.State.MICROPHONE_FAILED else state)
        if (message != null) { soundLive.text = message; soundMeter.progress = 0; return }
        val sensitivity = soundSensitivityCached
        soundLive.text = soundDebugLine(sensitivity)
        soundMeter.progress = if (SoundDebug.isStale(soundDebugAt, SystemClock.elapsedRealtime())) 0 else SoundDebug.meterPercent(soundDebugDbfs)
    }
    private fun startSoundDebug() {
        soundDebugAt = null
        val detector = SoundDetector { level ->
            // Only the level, in memory. The wake decision is re-evaluated with the live sensitivity on display.
            soundDebugDbfs = level
            soundDebugAt = SystemClock.elapsedRealtime()
        }
        if (detector.start()) soundDebug = detector else soundDebugFailed = true
    }
    private fun stopSoundDebug() {
        soundDebug?.stop()
        soundDebug = null
        soundDebugAt = null
        soundDebugDbfs = AudioLevel.SILENCE_DBFS
    }

    private fun refreshSoundCache() {
        soundEnabledCached = settings.soundEnabled
        soundSensitivityCached = settings.soundSensitivity
    }

    private fun refreshLaunchTarget() {
        val stored = settings.launchAppPackage
        launchStatus = AppLauncher.status(this, stored, settings.launchAppCertPin)
        launchTarget = if (launchStatus == LaunchStatus.READY) stored else null
        launchLabel = launchTarget?.let { AppLauncher.lookup(this, it)?.label }
    }
    private fun launchSummary(): String {
        val stored = settings.launchAppPackage ?: return "Nenhuma"
        return when (launchStatus) {
            LaunchStatus.READY -> (launchLabel ?: stored).let { if (it == stored) stored else "$it · $stored" }
            LaunchStatus.CHANGED -> "A app mudou · $stored · escolha-a de novo"
            LaunchStatus.UNPINNED -> "Sem verificação da assinatura · $stored · escolha-a de novo"
            else -> "Indisponível · $stored · escolha outra app"
        }
    }
    private fun launchNeedsOverlay() = Build.VERSION.SDK_INT >= 29 && launchTarget != null && !Settings.canDrawOverlays(this)
    private fun launchPermissionSummary(): String = when {
        launchTarget == null -> "Não necessária (nenhuma app escolhida)"
        Build.VERSION.SDK_INT < 29 -> "Não necessária neste Android"
        Settings.canDrawOverlays(this) -> "Permitido · Mostrar sobre outras apps"
        else -> "Por autorizar · toque para abrir «Mostrar sobre outras apps»; sem isto o Android pode impedir a abertura no arranque"
    }
    private fun chooseLaunchApp() {
        // Listing launcher apps can take a moment on a full tablet: keep it off the UI thread.
        Thread {
            val apps = AppLauncher.launchable(this)
            runOnUiThread { if (!isFinishing && !isDestroyed && registry.currentState.isAtLeast(Lifecycle.State.STARTED)) showLaunchPicker(apps) }
        }.start()
    }
    private fun showLaunchPicker(apps: List<LaunchableApp>) {
        val current = launchTarget
        val options = listOf("Nenhuma") + apps.map { "${it.label}\n${it.packageName}" }
        val selected = if (current == null) 0 else apps.indexOfFirst { it.packageName == current }.let { if (it < 0) -1 else it + 1 }
        choice("Abrir depois do arranque", options, selected) { which ->
            if (which == 0) settings.setLaunchChoice(null, null)
            else {
                val pkg = apps[which - 1].packageName
                val pin = CertPin.encode(AppLauncher.signingDigests(this, pkg))
                if (pin == null) { error("Não foi possível verificar a assinatura dessa app; não foi escolhida."); return@choice }
                settings.setLaunchChoice(pkg, pin)
            }
            refreshLaunchTarget()
            refreshPermissionStatus()
            if (launchNeedsOverlay()) error("Para abrir a app no arranque, permita também «Mostrar sobre outras apps».")
        }
    }
    private fun testLaunch() {
        refreshLaunchTarget()
        when (launchStatus) {
            LaunchStatus.NONE -> error("Escolha primeiro uma app para abrir.")
            LaunchStatus.CHANGED -> error("A app mudou desde que a escolheu. Escolha-a de novo.")
            LaunchStatus.UNPINNED -> error("A app escolhida não tem verificação da assinatura. Escolha-a de novo.")
            LaunchStatus.UNAVAILABLE -> error("A app escolhida já não está disponível.")
            LaunchStatus.READY -> if (!AppLauncher.launch(this, settings.launchChoice())) error("Não foi possível abrir a app escolhida.")
        }
    }
    private fun bootLaunchSummary(): String = when (RuntimeStatus.bootLaunch) {
        BootLaunchResult.NOT_ATTEMPTED -> "Sem tentativa desde que a Motion Wake está em execução"
        BootLaunchResult.REQUESTED -> "Pedida ao Android (o Android pode recusá-la sem avisar)"
        BootLaunchResult.FAILED -> "Não foi possível abrir a app"
    }

    private fun refreshPermissionStatus() = refreshers.forEach { it() }
    private fun requestRuntimePermissions() {
        val permissions = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(permissions.toTypedArray(), 1)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissionStatus()
        if (requestCode == 1) startCalibration()
        if (requestCode == 2) soundDebugFailed = false
        if (requestCode == 2 || requestCode == 3) applyChanges(affectsStream = requestCode == 3)
    }

    /** Why detection cannot start, or null. */
    private fun startProblem(): String? {
        if (!granted(Manifest.permission.CAMERA)) { requestRuntimePermissions(); return "Conceda a câmara e volte a ativar." }
        if (!LegacyAdminCleanup.run(this, settings)) return "Migração da administração pendente; volte a abrir a app."
        if (settings.idleScreenOff) {
            if (keyguard.isKeyguardSecure) return "O ecrã desligado só funciona com o bloqueio de ecrã em Nenhum."
            if (!Settings.System.canWrite(this)) return "Permita primeiro modificar definições do sistema."
        } else if (!Settings.canDrawOverlays(this)) return "Permita primeiro Mostrar sobre outras apps."
        return null
    }
    private fun setDetection(on: Boolean) {
        if (on) { startProblem()?.let { error(it); return } }
        settings.enabled = on
        if (on) restartService() else stopService(Intent(this, MotionService::class.java))
    }
    /**
     * Stream-affecting changes (stream on/off, credentials, camera, local network permission) restart the service now.
     * Other changes apply when this screen closes: detection is paused while it is open anyway, and an
     * earlier restart would only interrupt the stream for viewers.
     */
    private fun applyChanges(affectsStream: Boolean = false) {
        refreshPermissionStatus()
        if (!settings.enabled) return
        startProblem()?.let { error(it); return }
        if (affectsStream) restartService() else restartPending = true
    }
    private fun restartService() {
        restartPending = false
        // Stop fully before a new configuration; the restart is queued after onDestroy.
        stopService(Intent(this, MotionService::class.java))
        handler.post {
            try { ContextCompat.startForegroundService(this, Intent(this, MotionService::class.java)) }
            catch (_: RuntimeException) { settings.enabled = false; error("O Android bloqueou o início. Tente novamente com a app aberta.") }
        }
    }
    private fun setStream(on: Boolean) {
        if (on) {
            if (!StreamCredentials.valid(settings.streamUser, settings.streamPassword)) { error("Defina primeiro utilizador e palavra-passe."); return }
            if (Build.VERSION.SDK_INT >= 37 && !granted(Manifest.permission.ACCESS_LOCAL_NETWORK)) requestPermissions(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), 3)
        }
        settings.streamEnabled = on
        applyChanges(affectsStream = true)
    }
    private fun chooseIdleMode() {
        choice("Repouso sem movimento", listOf("Ecrã preto (predefinição)", "Ecrã desligado"), if (settings.idleScreenOff) 1 else 0) { which ->
            val screenOff = which == 1
            if (screenOff && keyguard.isKeyguardSecure) { error("O ecrã desligado só funciona com o bloqueio de ecrã em Nenhum."); return@choice }
            settings.idleScreenOff = screenOff
            applyChanges()
        }
    }
    private fun chooseCamera() {
        val provider = cameraProvider
        val options = mutableListOf<Pair<String, String>>()
        if (provider == null || provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) options += AppSettings.CAMERA_FRONT to "Frontal"
        if (provider != null && provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) options += AppSettings.CAMERA_BACK to "Traseira"
        if (provider == null) { error("Conceda a câmara para ver as câmaras disponíveis."); return }
        choice("Câmara", options.map { it.second }, options.indexOfFirst { it.first == settings.camera }) { which ->
            settings.camera = options[which].first
            startCalibration()
            applyChanges(affectsStream = true)
        }
    }

    private fun startCalibration() {
        if (!granted(Manifest.permission.CAMERA) || !registry.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!registry.currentState.isAtLeast(Lifecycle.State.STARTED)) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider
                stopCalibration()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(320, 240), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                calibrationDetector = MotionDetector()
                analysis.setAnalyzer(calibrationExecutor) { image ->
                    try {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastCalibrationAt >= 300) {
                            lastCalibrationAt = now
                            calibrationDetector.score(LumaGrid.sample(image))?.let { calibrationScore = it }
                        }
                    } catch (_: RuntimeException) { } finally { image.close() }
                }
                val back = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val front = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                val selector = if ((settings.camera == AppSettings.CAMERA_BACK && back) || !front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                calibration = arrayOf(preview, analysis)
                provider.bindToLifecycle(this, selector, *calibration)
            } catch (_: Exception) {
                calibrationScore = null
                stopCalibration()
            }
        }, ContextCompat.getMainExecutor(this))
    }
    private fun stopCalibration() {
        if (calibration.isNotEmpty()) cameraProvider?.unbind(*calibration)
        calibration = emptyArray()
    }

    override fun onStart() {
        super.onStart()
        RuntimeStatus.settingsOpen = true
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        startCalibration()
    }
    override fun onResume() {
        super.onResume()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        tabletAddress = RtspServer.localAddresses().firstOrNull()
        refreshSoundCache()
        refreshLaunchTarget()
        refreshPermissionStatus()
        soundDebugFailed = false
        handler.post(soundRefresh)
        LegacyAdminCleanup.run(this, settings)
        handler.post(refresh)
    }
    override fun onPause() {
        handler.removeCallbacks(refresh)
        handler.removeCallbacks(soundRefresh)
        stopSoundDebug()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onPause()
    }
    override fun onStop() {
        stopCalibration()
        calibrationScore = null
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        RuntimeStatus.settingsOpen = false
        if (restartPending && settings.enabled) restartService()
        super.onStop()
    }
    override fun onDestroy() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        calibrationExecutor.shutdownNow()
        super.onDestroy()
    }
}
