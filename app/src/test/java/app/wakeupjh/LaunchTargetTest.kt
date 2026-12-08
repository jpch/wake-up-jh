package app.wakeupjh

import org.junit.Assert.*
import org.junit.Test

class LaunchTargetTest {
    private val own = "app.wakeupjh"
    private val ha = "io.homeassistant.companion.android"
    private val launchable = setOf(ha, "io.homeassistant.companion.android.minimal", "com.example.clock", own)

    @Test fun acceptsALaunchablePackage() {
        assertEquals(ha, LaunchTarget.validate(ha, own, launchable))
        assertEquals("io.homeassistant.companion.android.minimal", LaunchTarget.validate("io.homeassistant.companion.android.minimal", own, launchable))
    }
    @Test fun trimsSurroundingWhitespace() = assertEquals(ha, LaunchTarget.validate("  $ha\n", own, launchable))
    @Test fun rejectsNullAndBlank() {
        for (value in listOf(null, "", "   ", "\n\t")) assertNull(value.toString(), LaunchTarget.validate(value, own, launchable))
    }
    @Test fun rejectsOwnPackageEvenIfLaunchable() {
        assertNull(LaunchTarget.validate(own, own, launchable))
        assertNull(LaunchTarget.validate(" $own ", own, launchable))
    }
    @Test fun rejectsNonLaunchablePackages() {
        assertNull(LaunchTarget.validate("com.example.uninstalled", own, launchable))
        assertNull(LaunchTarget.validate(ha, own, emptySet()))
        assertNull(LaunchTarget.validate("io.homeassistant.companion", own, launchable)) // prefix is not a match
    }
    @Test fun rejectsMalformedNamesAndComponentsOrIntentsInDisguise() {
        val hostile = listOf("nodots", ".leading.dot", "trailing.dot.", "a..b", "1abc.def", "com.example/.Main", "com.example.app/com.example.Main",
            "intent:#Intent;end", "content://x", "com.exa mple.app", "com.example.app;rm", "com.example.app\u0000x", "com.exämple.app", "a." + "b".repeat(300))
        for (name in hostile) assertNull(name, LaunchTarget.validate(name, own, launchable + name))
    }
    @Test fun wellFormedNames() {
        assertTrue(LaunchTarget.wellFormed("com.example.app_2"))
        assertFalse(LaunchTarget.wellFormed("com"))
        assertFalse(LaunchTarget.wellFormed(""))
    }
}
