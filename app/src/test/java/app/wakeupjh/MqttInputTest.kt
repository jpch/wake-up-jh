package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class MqttInputTest {
    @Test fun acceptsOnlyExactCommands() { assertEquals(true, MqttInput.command("ON".toByteArray(), false)); assertEquals(false, MqttInput.command("OFF".toByteArray(), false)) }
    @Test fun rejectsRetainedCommands() { assertNull(MqttInput.command("OFF".toByteArray(), true)) }
    @Test fun rejectsOversizedOrUnexpectedCommands() {
        for (value in listOf("on", "ON\n", "", "restart", "x".repeat(17), "OFF;reboot")) assertNull(MqttInput.command(value.toByteArray(), false))
    }
    @Test fun acceptsDnsAndIpv4() { for (h in listOf("broker", "broker.example.invalid", "192.168.1.1")) assertTrue(MqttInput.validHost(h)) }
    @Test fun rejectsUriInjection() {
        for (h in listOf("ssl://broker", "broker:1883", "broker/secret", "user@broker", "a b", "", "-a", "a..b", "a".repeat(64))) assertFalse(MqttInput.validHost(h))
    }
}
