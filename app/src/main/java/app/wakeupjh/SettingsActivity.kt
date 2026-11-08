package app.wakeupjh

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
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
    private lateinit var disableKeyguard: Switch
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
    private lateinit var adminStatus: TextView
    private lateinit var adminButton: Button
    private lateinit var adminHint: TextView
    private lateinit var restrictedSettingsHint: TextView
    private lateinit var appDetailsButton: Button
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            refreshAdminStatus()
            status.text = "${if (RuntimeStatus.running) "Em execução" else "Parado"}\n" +
                "${RuntimeStatus.message}\nFrames: ${RuntimeStatus.frames} · Movimento: ${"%.1f".format(RuntimeStatus.score * 100)}%"
            handler.postDelayed(this, 1000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        settings = AppSettings(this)
        contentLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 48, 24, 32) }
        setContentView(ScrollView(this).apply { addView(contentLayout) })
        text("Wake-up JH · 0.1.3", 24f)
        text("Análise local da câmara frontal, sem gravar imagens. Não altera o brilho. Para usar, permita câmara e notificações e ative o administrador do dispositivo.")
        adminStatus = text("", 20f)
        adminButton = button("Ativar administrador do dispositivo") { DeviceAdminActivation.open(this) }
        restrictedSettingsHint = text("Se o Android negar: Definições > Apps > Wake-up JH > ⋮ > Permitir definições restritas. Esta opção depende da versão/fabricante e só o utilizador a pode autorizar.")
        appDetailsButton = button("Abrir definições da app") { DeviceAdminActivation.openAppDetails(this) }
        text("O Android exige autorização de administrador para a API que apaga o ecrã, mesmo sem o bloquear. Este botão abre o pedido oficial: pode aceitar ou cancelar. Não transforma a app em dona do dispositivo.")
        adminHint = text("Modo Administrador: nas definições Android, escolha bloqueio do ecrã Nenhum para acordar diretamente na app que já estava à frente.")
        status = text("")
        enabled = toggle("Ativar deteção", settings.enabled)
        disableKeyguard = toggle("Desativar ecrã de bloqueio", settings.disableKeyguard)
        text("Apagar o ecrã não é bloquear. Como dono do dispositivo, esta opção remove o keyguard enquanto a deteção está ativa e repõe-o ao parar. Ligada por omissão no modo dono. Nunca remove PIN/padrão/password: retire-os manualmente. Sem dono, o Android pode limitar a remoção do ecrã Deslizar; recomenda-se bloqueio Nenhum nas definições.")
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
        button("Permitir câmara e notificações") { requestRuntimePermissions() }
        button("Guardar e aplicar") { save() }
        button("Parar já") {
            settings.enabled = false; enabled.isChecked = false
            stopService(Intent(this, MotionService::class.java))
            if (!DeviceKeyguard(this, settings).restore()) Toast.makeText(this, "Não foi possível repor o keyguard. Verifique o modo dono.", Toast.LENGTH_LONG).show()
        }
        text("Depois de iniciar, volte à app que pretende mostrar. As definições não abrem essa app automaticamente. Num Android recente, poderá ter de iniciar manualmente após reiniciar o tablet.")
    }
    private fun text(value: String, size: Float = 16f): TextView = TextView(this).apply { text = value; textSize = size; setPadding(0, 12, 0, 12); contentLayout.addView(this) }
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
    private fun refreshAdminStatus() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val access = AdminAccess.from(dpm.isDeviceOwnerApp(packageName), dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java)))
        adminStatus.text = getString(R.string.admin_access_status, access.label)
        adminButton.isEnabled = access.canActivate
        adminButton.visibility = if (access.canActivate) View.VISIBLE else View.GONE
        adminHint.visibility = if (access.needsNoLockHint) View.VISIBLE else View.GONE
        val restrictedVisibility = if (access.canActivate && Build.VERSION.SDK_INT >= 33) View.VISIBLE else View.GONE
        restrictedSettingsHint.visibility = restrictedVisibility
        appDetailsButton.visibility = restrictedVisibility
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
        val dpm = getSystemService(DevicePolicyManager::class.java)
        if (enabled.isChecked && !dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))) { error("Ative primeiro Administrador do dispositivo."); return }
        // Stop fully before allowing a new configuration; a restart is queued after onDestroy.
        stopService(Intent(this, MotionService::class.java))
        settings.idleSeconds = idle; settings.wakePercent = w; settings.keepPercent = k
        settings.deviceName = name; settings.mqttEnabled = mqtt.isChecked
        settings.host = hostname; settings.port = p; settings.user = user.text.toString()
        settings.password = password.text.toString(); settings.tls = tls.isChecked
        settings.disableKeyguard = disableKeyguard.isChecked
        settings.enabled = enabled.isChecked
        val keyguard = DeviceKeyguard(this, settings)
        if (!settings.enabled || !settings.disableKeyguard) {
            if (!keyguard.restore()) { error("Não foi possível repor o keyguard. Verifique o modo dono."); return }
        }
        if (settings.enabled && keyguard.prepare() == KeyguardPolicy.Mode.BLOCKED) {
            settings.enabled = false; enabled.isChecked = false
            error("O Android recusou desativar o bloqueio. Retire PIN/padrão/password manualmente e volte a ativar.")
            return
        }
        if (settings.enabled) {
            handler.post { try { ContextCompat.startForegroundService(this, Intent(this, MotionService::class.java)) }
                catch (_: RuntimeException) {
                    settings.enabled = false; enabled.isChecked = false
                    DeviceKeyguard(this, settings).restore()
                    error("O Android bloqueou o início. Tente novamente com a app aberta.")
                } }
        }
        Toast.makeText(this, "Definições guardadas", Toast.LENGTH_SHORT).show()
    }
    override fun onResume() {
        super.onResume()
        refreshAdminStatus()
        if (!settings.enabled && !DeviceKeyguard(this, settings).restore()) Toast.makeText(this, "Reposição do keyguard pendente. Verifique o modo dono.", Toast.LENGTH_LONG).show()
        KeyguardDismissFallback.attach(this)
        if (settings.enabled) DeviceKeyguard(this, settings).dismissIfNeeded()
        handler.post(refresh)
    }
    override fun onPause() { KeyguardDismissFallback.detach(this); handler.removeCallbacks(refresh); super.onPause() }
}
