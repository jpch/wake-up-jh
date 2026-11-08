package app.wakeupjh

object MqttInput {
    fun command(payload: ByteArray, retained: Boolean): Boolean? {
        if (retained || payload.size > 16) return null
        return when (payload.toString(Charsets.UTF_8)) { "ON" -> true; "OFF" -> false; else -> null }
    }
    fun validHost(host: String): Boolean = host.length in 1..253 && host.split('.').all {
        it.length in 1..63 && it.matches(Regex("[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?"))
    }
}
