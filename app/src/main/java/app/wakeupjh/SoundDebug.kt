package app.wakeupjh

import java.util.Locale

/**
 * Pure rules for the sound debug line in settings. The level is a single number held in memory by the caller;
 * nothing here logs, stores or sends it.
 */
object SoundDebug {
    /** A reading older than this is shown as "measuring" again. */
    const val STALE_MS = 1_500L
    private const val METER_FLOOR_DBFS = -80.0

    data class Reading(val dbfs: Double, val thresholdDbfs: Double, val wouldWake: Boolean)

    enum class State { SOUND_OFF, SERVICE_STOPPED, MIC_UNAVAILABLE, STALE, LIVE }

    /** What the settings sound debug can show. It never opens the microphone itself: it mirrors the service's detector. */
    fun state(soundEnabled: Boolean, serviceRunning: Boolean, micActive: Boolean, lastReadingAt: Long?, now: Long): State = when {
        !soundEnabled -> State.SOUND_OFF
        !serviceRunning -> State.SERVICE_STOPPED
        !micActive -> State.MIC_UNAVAILABLE
        isStale(lastReadingAt, now) -> State.STALE
        else -> State.LIVE
    }

    /** Evaluated with the current [sensitivity] on every refresh, so slider changes show up live. */
    fun reading(dbfs: Double, sensitivity: Int) =
        Reading(dbfs, AudioLevel.thresholdDbfs(sensitivity), AudioLevel.isLoud(dbfs, sensitivity))

    fun isStale(lastReadingAt: Long?, now: Long) = lastReadingAt == null || now - lastReadingAt > STALE_MS

    fun format(reading: Reading): String =
        "Som agora: ${level(reading.dbfs)} dBFS · acorda a partir de ${level(reading.thresholdDbfs)} dBFS" +
            if (reading.wouldWake) " · ACORDARIA" else ""

    fun message(state: State): String? = when (state) {
        State.SOUND_OFF -> "Ligue a deteção por som"
        State.SERVICE_STOPPED -> "Serviço parado"
        State.MIC_UNAVAILABLE -> "Microfone indisponível no serviço (o Android só o permite depois de abrir a app)"
        State.STALE -> "Som agora: sem leitura"
        State.LIVE -> null
    }

    /** 0–100 for a progress bar, from -80 dBFS (silence) to 0 dBFS (full scale). */
    fun meterPercent(dbfs: Double): Int =
        if (!dbfs.isFinite()) 0 else (((dbfs - METER_FLOOR_DBFS) / -METER_FLOOR_DBFS) * 100).toInt().coerceIn(0, 100)

    private fun level(value: Double) = String.format(Locale.ROOT, "%.0f", value)
}


/** Pure decision for the service's own sound detector. While sound detection is on, the service keeps the microphone. */
object SoundReconcile {
    enum class Action { NONE, START, STOP }

    /**
     * [running]: the service detector is running. [micTypeHeld]: the foreground service has the microphone type.
     * Stop only when sound was switched off (the user asked) or the detector died; start when wanted, allowed and not running.
     * Opening or closing settings never appears here.
     */
    fun reconcile(soundEnabled: Boolean, micTypeHeld: Boolean, running: Boolean): Action = when {
        running && (!soundEnabled || !micTypeHeld) -> Action.STOP
        !running && soundEnabled && micTypeHeld -> Action.START
        else -> Action.NONE
    }

    /**
     * Whether settings may ask the running service to add the microphone foreground-service type. Only while
     * SettingsActivity is visible: Android 14+ refuses the microphone type to an app in the background.
     */
    fun mayRequestMicType(soundEnabled: Boolean, settingsVisible: Boolean, micTypeHeld: Boolean) =
        soundEnabled && settingsVisible && !micTypeHeld
}
