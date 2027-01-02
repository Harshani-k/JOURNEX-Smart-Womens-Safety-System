package com.journex.safety.location

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class DemoScenario(val title: String) {
    NONE("Live GPS"),
    NORMAL_COMMUTE("Normal Commute"),
    ROUTE_DEVIATION("Route Deviation (~500m)"),
    UNEXPECTED_STOP("Unexpected Stop")
}

/**
 * Deterministic mock GPS playback controller for viva / evaluator demonstrations.
 * Generates realistic GpsLocationFix sequences without requiring physical travel.
 */
object SimulationManager {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var playbackJob: Job? = null

    private val _isDemoModeEnabled = MutableStateFlow(false)
    val isDemoModeEnabled: StateFlow<Boolean> = _isDemoModeEnabled.asStateFlow()

    private val _activeScenario = MutableStateFlow(DemoScenario.NONE)
    val activeScenario: StateFlow<DemoScenario> = _activeScenario.asStateFlow()

    private val _statusMessage = MutableStateFlow("Demo Mode Off (using real GPS)")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _simulatedFixes = MutableSharedFlow<GpsLocationFix>(replay = 1, extraBufferCapacity = 16)
    val simulatedFixes: SharedFlow<GpsLocationFix> = _simulatedFixes.asSharedFlow()

    fun setDemoModeEnabled(enabled: Boolean) {
        _isDemoModeEnabled.value = enabled
        if (!enabled) {
            stopScenario()
            _statusMessage.value = "Demo Mode Off (using real GPS)"
        } else {
            _statusMessage.value = "Demo Mode Ready — select a scenario to play"
        }
    }

    fun generateScenarioFixes(
        scenario: DemoScenario,
        startLat: Double = 11.0168,
        startLng: Double = 76.9558,
        destLat: Double = 11.0258,
        destLng: Double = 77.0166,
        baseTimestampMs: Long = System.currentTimeMillis()
    ): List<GpsLocationFix> {
        return when (scenario) {
            DemoScenario.NONE -> emptyList()
            DemoScenario.NORMAL_COMMUTE -> {
                (0..4).map { step ->
                    val fraction = step / 4.0
                    GpsLocationFix(
                        latitude = startLat + (destLat - startLat) * fraction,
                        longitude = startLng + (destLng - startLng) * fraction,
                        accuracy = 8.0f,
                        speed = 8.5f,
                        bearing = 75f,
                        timestamp = baseTimestampMs + step * 3000L,
                        provider = "demo_sim_normal"
                    )
                }
            }
            DemoScenario.ROUTE_DEVIATION -> {
                // Step 0 on-corridor, Steps 1..3 shifted ~0.0045 deg (~500m) north off-corridor
                listOf(0.0, 0.0045, 0.0052, 0.0055).mapIndexed { step, latOffset ->
                    val fraction = (step + 1) / 5.0
                    GpsLocationFix(
                        latitude = startLat + (destLat - startLat) * fraction + latOffset,
                        longitude = startLng + (destLng - startLng) * fraction,
                        accuracy = 10.0f,
                        speed = 9.0f,
                        bearing = 15f,
                        timestamp = baseTimestampMs + step * 3000L,
                        provider = "demo_sim_deviation"
                    )
                }
            }
            DemoScenario.UNEXPECTED_STOP -> {
                val midLat = (startLat + destLat) / 2.0
                val midLng = (startLng + destLng) / 2.0
                (0..3).map { step ->
                    GpsLocationFix(
                        latitude = midLat,
                        longitude = midLng,
                        accuracy = 8.0f,
                        speed = 0.0f,
                        bearing = 0f,
                        timestamp = baseTimestampMs + step * 3000L,
                        provider = "demo_sim_stop"
                    )
                }
            }
        }
    }

    fun startScenario(
        scenario: DemoScenario,
        startLat: Double = 11.0168,
        startLng: Double = 76.9558,
        destLat: Double = 11.0258,
        destLng: Double = 77.0166,
        stepDelayMs: Long = 2500L
    ) {
        if (scenario == DemoScenario.NONE) {
            stopScenario()
            return
        }
        playbackJob?.cancel()
        _isDemoModeEnabled.value = true
        _activeScenario.value = scenario

        val fixes = generateScenarioFixes(scenario, startLat, startLng, destLat, destLng)
        playbackJob = scope.launch {
            fixes.forEachIndexed { idx, fix ->
                val liveFix = fix.copy(timestamp = System.currentTimeMillis())
                _statusMessage.value = "Playing ${scenario.title}: step ${idx + 1}/${fixes.size}"
                _simulatedFixes.emit(liveFix)
                if (idx < fixes.lastIndex) {
                    delay(stepDelayMs)
                }
            }
            _statusMessage.value = "${scenario.title} playback finished"
            _activeScenario.value = DemoScenario.NONE
        }
    }

    fun stopScenario() {
        playbackJob?.cancel()
        playbackJob = null
        _activeScenario.value = DemoScenario.NONE
        if (_isDemoModeEnabled.value) {
            _statusMessage.value = "Demo Mode Ready — select a scenario to play"
        }
    }
}
