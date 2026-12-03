package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class SettingsMigrationTest {
    /** Applies a plan to an in-memory store, as AppSettings.migrateLegacyThresholds does to the preferences. */
    private fun migrate(store: MutableMap<String, Int>): LegacyThresholds.Plan {
        val plan = LegacyThresholds.plan(store.filterKeys { it in listOf("wake", "keep", "sensitivity") })
        plan.remove.forEach { store.remove(it) }; store.putAll(plan.put)
        return plan
    }

    @Test fun legacyWakeBecomesSensitivityAndKeysAreRemoved() {
        val store = mutableMapOf("wake" to 12, "keep" to 3, "idle" to 30)
        migrate(store)
        assertEquals(mapOf("sensitivity" to Sensitivity.DEFAULT, "idle" to 30), store)
        val other = mutableMapOf("wake" to 5, "keep" to 2); migrate(other)
        assertEquals(Sensitivity.fromWakePercent(5), other["sensitivity"])
        assertTrue(other["sensitivity"]!! > Sensitivity.DEFAULT) // Lower % was more sensitive.
    }
    @Test fun keepWithoutWakeIsJustRemoved() {
        val store = mutableMapOf("keep" to 3); val plan = migrate(store)
        assertTrue(store.isEmpty()); assertEquals(setOf("keep"), plan.remove); assertTrue(plan.put.isEmpty())
    }
    @Test fun wakeWithoutKeepStillMigrates() {
        val store = mutableMapOf("wake" to 20); migrate(store)
        assertEquals(mapOf("sensitivity" to Sensitivity.fromWakePercent(20)), store)
    }
    @Test fun existingSensitivityWinsOverLegacyValues() {
        val store = mutableMapOf("wake" to 5, "keep" to 2, "sensitivity" to 77); migrate(store)
        assertEquals(mapOf("sensitivity" to 77), store)
    }
    @Test fun nothingToMigrateIsEmptyPlan() {
        assertTrue(LegacyThresholds.plan(emptyMap()).isEmpty())
        assertTrue(LegacyThresholds.plan(mapOf("sensitivity" to 40)).isEmpty())
    }
    @Test fun migrationIsIdempotent() {
        val store = mutableMapOf("wake" to 12, "keep" to 3)
        migrate(store); val after = store.toMap()
        assertTrue(migrate(store).isEmpty()); assertEquals(after, store)
    }
    @Test fun appSettingsAppliesThePlanAndDefaultsStayOff() {
        val source = java.io.File("src/main/java/app/wakeupjh/AppSettings.kt").readText()
        val migrate = source.substringAfter("fun migrateLegacyThresholds()").substringBefore("var idleScreenOff")
        assertTrue(migrate.contains("LegacyThresholds.plan(")); assertTrue(migrate.contains("editor.commit()"))
        assertFalse(source.contains("var wakePercent")); assertFalse(source.contains("var keepPercent"))
        for (offByDefault in listOf("getBoolean(\"sound\", false)", "getBoolean(\"stream\", false)", "getString(\"camera\", CAMERA_FRONT)")) assertTrue(offByDefault, source.contains(offByDefault))
    }
}
