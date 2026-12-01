package app.wakeupjh

import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocketFactory

/** MQTT is optional: all network setup/teardown stays off the camera and main threads. */
class MqttBridge(private val settings: AppSettings, private val command: (Boolean) -> Unit) {
    private val closed = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val base = "motionwake/" + settings.deviceId
    @Volatile private var client: MqttAsyncClient? = null
    @Volatile private var motion = false
    @Volatile private var screen = false
    fun start() {
        executor.execute {
            if (closed.get()) return@execute
            try {
                val c = MqttAsyncClient("${if (settings.tls) "ssl" else "tcp"}://${settings.host}:${settings.port}", "mw-${settings.deviceId}", MemoryPersistence())
                client = c
                c.setCallback(object : MqttCallbackExtended {
                    override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                        if (closed.get()) return
                        discover()
                        try {
                            c.subscribe("$base/screen/set", 1)
                            publish("$base/availability", "online")
                            publishState()
                        } catch (_: MqttException) { }
                    }
                    override fun connectionLost(cause: Throwable?) { /* Paho reconnects with bounded backoff. */ }
                    override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
                    override fun messageArrived(topic: String?, message: MqttMessage?) {
                        if (closed.get() || topic != "$base/screen/set" || message == null) return
                        MqttInput.command(message.payload, message.isRetained)?.let(command)
                    }
                })
                val options = MqttConnectOptions().apply {
                    isAutomaticReconnect = true
                    isCleanSession = true
                    connectionTimeout = 10
                    keepAliveInterval = 30
                    maxInflight = 4
                    if (settings.user.isNotEmpty()) userName = settings.user
                    if (settings.password.isNotEmpty()) password = settings.password.toCharArray()
                    if (settings.tls) {
                        socketFactory = SSLSocketFactory.getDefault()
                        isHttpsHostnameVerificationEnabled = true
                    }
                    setWill("$base/availability", "offline".toByteArray(), 1, true)
                }
                connect(c, options)
            } catch (_: Exception) { /* Local motion control remains available. Never log credentials. */ }
        }
    }
    private fun connect(c: MqttAsyncClient, options: MqttConnectOptions) {
        if (closed.get()) return
        fun retry() {
            if (!closed.get()) try { executor.schedule({ connect(c, options) }, 10, TimeUnit.SECONDS) } catch (_: java.util.concurrent.RejectedExecutionException) { }
        }
        try {
            c.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(token: IMqttToken?) = Unit
                override fun onFailure(token: IMqttToken?, exception: Throwable?) { retry() }
            })
        } catch (_: MqttException) { retry() }
    }
    private fun discover() {
        val id = settings.deviceId
        val device = JSONObject().put("identifiers", org.json.JSONArray().put("motionwake_$id"))
            .put("name", settings.deviceName).put("manufacturer", "Motion Wake").put("model", "Android motion utility").put("sw_version", "0.1.5")
        for ((component, entity) in listOf("binary_sensor" to "motion", "switch" to "screen")) {
            val json = JSONObject().put("name", if (entity == "motion") "Movimento" else "Ecrã")
                .put("unique_id", "motionwake_${id}_$entity").put("device", device)
                .put("state_topic", "$base/$entity/state").put("availability_topic", "$base/availability")
                .put("payload_on", "ON").put("payload_off", "OFF")
            if (entity == "motion") json.put("device_class", "motion") else json.put("command_topic", "$base/screen/set")
            publish("homeassistant/$component/motionwake_$id/$entity/config", json.toString())
        }
    }
    fun state(isMotion: Boolean, isScreenOn: Boolean) {
        if (motion == isMotion && screen == isScreenOn) return
        motion = isMotion; screen = isScreenOn
        publishState()
    }
    private fun publishState() { publish("$base/motion/state", if (motion) "ON" else "OFF"); publish("$base/screen/state", if (screen) "ON" else "OFF") }
    private fun publish(topic: String, value: String) {
        val c = client ?: return
        if (closed.get() || !c.isConnected) return
        try { c.publish(topic, value.toByteArray(Charsets.UTF_8), 1, true) } catch (_: MqttException) { }
    }
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        executor.execute {
            val c = client
            try {
                if (c?.isConnected == true) {
                    c.publish("$base/availability", "offline".toByteArray(), 1, true).waitForCompletion(1000)
                    c.disconnectForcibly(100, 100, false)
                }
            } catch (_: Exception) { }
            try { c?.close(true) } catch (_: Exception) { }
        }
        executor.shutdown()
    }
}
