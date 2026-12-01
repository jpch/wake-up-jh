package app.wakeupjh

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.core.content.ContextCompat

class SettingsActivity : Activity() {
    private lateinit var settings: AppSettings
    private lateinit var contentLayout: LinearLayout
    private lateinit var enabled: Switch
    private lateinit var timeout: EditText
    private lateinit var wake: EditText
    private lateinit var keep: EditText
    private lateinit var device: EditText
    private lateinit var mqtt: Switch
    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var user: EditText
    private lateinit var password: EditText
    private lateinit var tls: Switch
    private lateinit var status: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var writeStatus: TextView
    private lateinit var permissionsLayout: LinearLayout
    private lateinit var blackMode: RadioButton
    private lateinit var offMode: RadioButton
    private lateinit var keyguard: KeyguardManager
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            refreshPermissionStatus()
            status.text = "${if (RuntimeStatus.running) "Em execução" else "Parado"}\n" +
                "${RuntimeStatus.message}\nFrames: ${RuntimeStatus.frames} · Movimento: ${"%.1f".format(RuntimeStatus.score * 100)}%"
            handler.postDelayed(this, 1000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        settings = AppSettings(this)
        keyguard = getSystemService(KeyguardManager::class.java)
        contentLayout = LinearLayout(this).apply { filterTouchesWhenObscured = true; orientation = LinearLayout.VERTICAL; setPadding(24, 48, 24, 32) }
        setContentView(ScrollView(this).apply { addView(contentLayout) })
        LegacyAdminCleanup.run(this, settings)
        text("Motion Wake · 0.1.5", 24f)
        text("Análise local da câmara frontal, sem gravar imagens. Sem movimento, o ecrã pode ficar preto (como até agora) ou mesmo desligado. Não bloqueia nem abre outra app.")
        text("Permissões", 18f)
        permissionsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 8)
        }
        contentLayout.addView(permissionsLayout)
        overlayStatus = permissionStatus()
        permissionButton("Permitir Mostrar sobre outras apps") { ManualPermissions.overlay(this) }
        permissionButton("Abrir definições da app") { ManualPermissions.details(this) }
        permissionButton("Bateria: configurar Sem restrições") { ManualPermissions.battery(this) }
        permissionButton("Permitir câmara e notificações") { requestRuntimePermissions() }
        writeStatus = permissionStatus()
        permissionButton("Permitir modificar definições do sistema") { ManualPermissions.writeSettings(this) }
        if (Build.VERSION.SDK_INT >= 33) text("Se o Android negar: Definições > Apps > Motion Wake > ⋮ > Permitir definições restritas (se disponível). Só o utilizador pode autorizar.", 14f)
        text("Na ficha Android, abra Bateria e escolha Sem restrições, se disponível. O caminho varia com o fabricante. Câmara e ecrã ligados consomem energia.", 14f)
        text("Repouso sem movimento", 18f)
        val modes = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL; setPadding(0, 4, 0, 4) }
        blackMode = RadioButton(this).apply { text = "Ecrã preto (como agora)"; id = View.generateViewId() }
        offMode = RadioButton(this).apply { text = "Ecrã desligado"; id = View.generateViewId() }
        modes.addView(blackMode)
        modes.addView(offMode)
        modes.check(if (settings.idleScreenOff) offMode.id else blackMode.id)
        contentLayout.addView(modes)
        text("O ecrã preto mantém o ecrã ligado, com uma camada preta e brilho mínimo. O ecrã desligado apaga mesmo o ecrã, encurtando o tempo até apagar nas definições do sistema e restaurando-o ao acordar. Serve para tablets sem bloqueio de ecrã. Não usa administrador do dispositivo.", 14f)
        text("Com o ecrã preto, o Android pode manter barras, gestos e indicadores de privacidade por cima; a app não contorna estas proteções.", 14f)
        status = text("")
        enabled = toggle("Ativar deteção", settings.enabled)
        timeout = field("Segundos sem movimento (5–3600)", settings.idleSeconds.toString(), true)
        text("Sensibilidade: percentagem de píxeis alterados; menor = mais sensível. O limiar de manter ligado deve ser ≤ ao de acender.")
        wake = field("Acender: % de píxeis (1–100)", settings.wakePercent.toString(), true)
        keep = field("Manter ligado: % de píxeis (1–100)", settings.keepPercent.toString(), true)
        device = field("Nome do tablet (1–64 caracteres)", settings.deviceName)
        mqtt = toggle("Home Assistant / MQTT (opcional)", settings.mqttEnabled)
        host = field("Host do broker (DNS ou IPv4, sem esquema)", settings.host)
        port = field("Porta MQTT", settings.port.toString(), true)
        user = field("Utilizador MQTT", settings.user)
        password = field("Palavra-passe MQTT", settings.password).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
        }
        tls = toggle("TLS: validar certificado e nome do servidor", settings.tls)
        text("Sem TLS, credenciais e comandos circulam sem cifra. Use apenas numa LAN de confiança e dê a cada tablet um utilizador/ACL próprios. Porta habitual: 8883 com TLS; 1883 sem TLS.")
        button("Guardar e aplicar") { save() }
        button("Parar já") {
            settings.enabled = false; enabled.isChecked = false
            stopService(Intent(this, MotionService::class.java))
        }
        text("Depois de iniciar, volte à app que pretende mostrar. As definições não abrem essa app automaticamente. Num Android recente, poderá ter de iniciar manualmente após reiniciar o tablet.")
    }
    private fun text(value: String, size: Float = 16f): TextView = TextView(this).apply { text = value; textSize = size; setPadding(0, 12, 0, 12); contentLayout.addView(this) }
    private fun permissionStatus(): TextView = TextView(this).apply {
        textSize = 15f
        setPadding(0, 6, 0, 2)
        permissionsLayout.addView(this)
    }
    private fun permissionButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        setOnClickListener { action() }
        setPadding(16, 8, 16, 8)
        minimumHeight = 0
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.topMargin = 2
        params.bottomMargin = 2
        layoutParams = params
        permissionsLayout.addView(this)
    }
    private fun field(label: String, value: String, number: Boolean = false): EditText {
        text(label)
        return EditText(this).apply {
            setText(value); isSingleLine = true
            inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            isSaveEnabled = false
            contentLayout.addView(this)
        }
    }
    private fun toggle(label: String, value: Boolean): Switch = Switch(this).apply { text = label; isChecked = value; setPadding(0, 16, 0, 16); contentLayout.addView(this) }
    private fun button(label: String, action: () -> Unit): Button = Button(this).apply { text = label; setOnClickListener { action() }; contentLayout.addView(this) }
    private fun refreshPermissionStatus() {
        overlayStatus.text = if (Settings.canDrawOverlays(this)) "Mostrar sobre outras apps: permitido" else "Mostrar sobre outras apps: por autorizar"
        writeStatus.text = if (Settings.System.canWrite(this)) "Modificar definições do sistema: permitido" else "Modificar definições do sistema: por autorizar"
    }
    private fun requestRuntimePermissions() {
        val permissions = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 37 && mqtt.isChecked) permissions.add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        requestPermissions(permissions.toTypedArray(), 1)
    }
    private fun save() {
        val idle = timeout.text.toString().toIntOrNull()
        val w = wake.text.toString().toIntOrNull()
        val k = keep.text.toString().toIntOrNull()
        val p = port.text.toString().toIntOrNull()
        val name = device.text.toString().trim()
        val hostname = host.text.toString().trim()
        fun error(message: String) { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
        if (idle == null || idle !in 5..3600 || w == null || w !in 1..100 || k == null || k !in 1..w) { error("Valide tempo e sensibilidades (manter ≤ acender)."); return }
        if (name.isBlank() || name.length > 64) { error("O nome deve ter entre 1 e 64 caracteres."); return }
        if (p == null || p !in 1..65535 || (mqtt.isChecked && !MqttInput.validHost(hostname))) { error("Host ou porta MQTT inválidos."); return }
        if (enabled.isChecked && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestRuntimePermissions(); error("Conceda a câmara e volte a guardar."); return }
        if (mqtt.isChecked && Build.VERSION.SDK_INT >= 37 && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) { requestRuntimePermissions(); error("Permita acesso à rede local para MQTT e volte a guardar."); return }
        if (!LegacyAdminCleanup.run(this, settings)) { error("Migração da administração pendente; volte a abrir a app."); return }
        val screenOff = offMode.isChecked
        if (enabled.isChecked && screenOff) {
            if (keyguard.isKeyguardSecure) { error("O ecrã desligado só funciona com o bloqueio de ecrã em Nenhum."); return }
            if (!Settings.System.canWrite(this)) { error("Permita primeiro modificar definições do sistema."); return }
        }
        if (enabled.isChecked && !screenOff && !Settings.canDrawOverlays(this)) { error("Permita primeiro Mostrar sobre outras apps."); return }
        // Stop fully before allowing a new configuration; a restart is queued after onDestroy.
        stopService(Intent(this, MotionService::class.java))
        settings.idleSeconds = idle; settings.wakePercent = w; settings.keepPercent = k
        settings.deviceName = name; settings.mqttEnabled = mqtt.isChecked
        settings.host = hostname; settings.port = p; settings.user = user.text.toString()
        settings.password = password.text.toString(); settings.tls = tls.isChecked
        settings.idleScreenOff = screenOff
        settings.enabled = enabled.isChecked
        if (settings.enabled) {
            handler.post { try { ContextCompat.startForegroundService(this, Intent(this, MotionService::class.java)) }
                catch (_: RuntimeException) {
                    settings.enabled = false; enabled.isChecked = false
                    error("O Android bloqueou o início. Tente novamente com a app aberta.")
                } }
        }
        Toast.makeText(this, "Definições guardadas", Toast.LENGTH_SHORT).show()
    }
    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        LegacyAdminCleanup.run(this, settings)
        handler.post(refresh)
    }
    override fun onPause() { handler.removeCallbacks(refresh); super.onPause() }
}
