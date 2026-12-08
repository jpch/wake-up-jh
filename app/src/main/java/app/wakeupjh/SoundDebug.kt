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

    enum class State { DISABLED, NEEDS_PERMISSION, MICROPHONE_FAILED, WAITING_FOR_SERVICE, RUN }

    /** Evaluated with the current [sensitivity] on every refresh, so slider changes show up live. */
    fun reading(dbfs: Double, sensitivity: Int) =
        Reading(dbfs, AudioLevel.thresholdDbfs(sensitivity), AudioLevel.isLoud(dbfs, sensitivity))

    fun isStale(lastReadingAt: Long?, now: Long) = lastReadingAt == null || now - lastReadingAt > STALE_MS

    /**
     * What the settings screen should do about the microphone.
     * [backgroundHoldsMicrophone]: the service's own detector is still running; settings waits for it to pause.
     */
    fun plan(soundEnabled: Boolean, permissionGranted: Boolean, backgroundHoldsMicrophone: Boolean, failed: Boolean): State = when {
        !soundEnabled -> State.DISABLED
        !permissionGranted -> State.NEEDS_PERMISSION
        failed -> State.MICROPHONE_FAILED
        backgroundHoldsMicrophone -> State.WAITING_FOR_SERVICE
        else -> State.RUN
    }

    fun format(reading: Reading): String =
        "Som agora: ${level(reading.dbfs)} dBFS · acorda a partir de ${level(reading.thresholdDbfs)} dBFS" +
            if (reading.wouldWake) " · ACORDARIA" else ""

    fun message(state: State): String? = when (state) {
        State.DISABLED -> "Depuração do som: ative a deteção por som para ver o nível."
        State.NEEDS_PERMISSION -> "Depuração do som: o microfone não está autorizado. Autorize-o na linha Microfone."
        State.MICROPHONE_FAILED -> "Microfone indisponível ou ocupado. Feche outras apps que o usem e volte a abrir as definições."
        State.WAITING_FOR_SERVICE -> "A aguardar que a deteção em segundo plano liberte o microfone…"
        State.RUN -> null
    }

    /** 0–100 for a progress bar, from -80 dBFS (silence) to 0 dBFS (full scale). */
    fun meterPercent(dbfs: Double): Int =
        if (!dbfs.isFinite()) 0 else (((dbfs - METER_FLOOR_DBFS) / -METER_FLOOR_DBFS) * 100).toInt().coerceIn(0, 100)

    private fun level(value: Double) = String.format(Locale.ROOT, "%.0f", value)
}

/** Pure hand-off of the microphone between the service's detector and the settings debug. */
object SoundHandOff {
    enum class Action { NONE, PAUSE, RESUME }

    /**
     * [running]: the service detector is running. [pausedBySettings]: the service stopped it because settings opened.
     * Settings open -> pause a running detector. Settings closed -> resume only if it was paused by settings and the
     * microphone is allowed for this service run.
     */
    fun next(settingsOpen: Boolean, soundEnabled: Boolean, running: Boolean, pausedBySettings: Boolean, micAllowed: Boolean): Action = when {
        !soundEnabled -> Action.NONE
        settingsOpen -> if (running) Action.PAUSE else Action.NONE
        pausedBySettings && micAllowed -> Action.RESUME
        else -> Action.NONE
    }

    /** A service start while settings is open must not open the microphone; it is resumed when settings closes. */
    fun deferStart(settingsOpen: Boolean, soundEnabled: Boolean) = settingsOpen && soundEnabled
}
