package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class SettingsMigrationTest {
    @Test fun legacyWakeBecomesSensitivity() {
        assertEquals(Sensitivity.DEFAULT, AppSettings.migratedSensitivity(12, hasSensitivity = false))
        assertEquals(Sensitivity.fromWakePercent(5), AppSettings.migratedSensitivity(5, hasSensitivity = false))
        assertTrue(AppSettings.migratedSensitivity(5, false)!! > AppSettings.migratedSensitivity(20, false)!!) // Lower % was more sensitive.
    }
    @Test fun existingSensitivityWins() { assertNull(AppSettings.migratedSensitivity(5, hasSensitivity = true)) }
    @Test fun nothingToMigrate() { assertNull(AppSettings.migratedSensitivity(null, hasSensitivity = false)) }
    @Test fun migrationRemovesLegacyKeysAndKeepsDefaultsOff() {
        val source = java.io.File("src/main/java/app/wakeupjh/AppSettings.kt").readText()
        val migrate = source.substringAfter("fun migrateLegacyThresholds()").substringBefore("var idleScreenOff")
        assertTrue(migrate.contains(".remove(\"wake\").remove(\"keep\")"))
        assertTrue(migrate.contains("commit()"))
        assertFalse(source.contains("var wakePercent")); assertFalse(source.contains("var keepPercent"))
        for (offByDefault in listOf("getBoolean(\"sound\", false)", "getBoolean(\"stream\", false)", "getString(\"camera\", CAMERA_FRONT)")) assertTrue(offByDefault, source.contains(offByDefault))
    }
}
