package com.nexusui.launcher.obd

/** Engine data available on a typical manual-gearbox car via standard OBD-II PIDs. */
data class ObdData(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val coolantC: Int? = null,
    val batteryV: Double? = null,
    // Extra live data, only polled while the Car settings page is open.
    val loadPct: Int? = null,
    val throttlePct: Int? = null,
    val intakeC: Int? = null,
    val mafGs: Double? = null,
    val timingDeg: Double? = null,
    val stftPct: Double? = null,
    val ltftPct: Double? = null,
    /** Fuel tank level (PID 2F); null if the car doesn't report it. */
    val fuelPct: Int? = null,
    /** [fuelPct] is NexusUI's estimate (fuel burned since the last fill-up), not the car's reading. */
    val fuelEstimated: Boolean = false,
    /** The car's own odometer (PID A6, km); null if it doesn't report it ("A6" in [unsupported]) or not read yet. */
    val odometerKm: Double? = null,
    /** Manifold pressure, used for fuel consumption when there's no MAF sensor. */
    val mapKpa: Int? = null,
    /** When speed/RPM were last read, for integrating distance and fuel. */
    val sampleAtMs: Long = 0,
    /** Extra PIDs the ECU answered with NO DATA (shown as "Not supported"). */
    val unsupported: Set<String> = emptySet(),
)

enum class ObdStatus { DISCONNECTED, CONNECTING, CONNECTED, DEMO, ERROR }

data class ObdState(
    val status: ObdStatus = ObdStatus.DISCONNECTED,
    val data: ObdData = ObdData(),
    val message: String? = null,
)

/** Result of reading / clearing trouble codes. */
data class DiagState(
    val busy: Boolean = false,
    /** Check-engine light state from PID 01 01, null until read. */
    val milOn: Boolean? = null,
    val stored: List<String>? = null,
    val pending: List<String>? = null,
    val message: String? = null,
    val error: Boolean = false,
)
