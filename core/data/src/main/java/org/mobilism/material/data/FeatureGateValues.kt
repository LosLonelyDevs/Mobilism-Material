package org.mobilism.material.data

import org.json.JSONObject

data class GateRequest(val usernameHash: String?)

class FeatureGateValues private constructor(private val values: Map<FeatureGate, Boolean>,
    private val sampling: Map<FeatureGate, Int> = emptyMap(), private val recorder: ((FeatureGate, Boolean) -> Unit)? = null) {
    operator fun get(gate: FeatureGate): Boolean {
        val passed = values[gate] ?: gate.fallback
        val rate = sampling[gate] ?: 0
        if (recorder != null && rate > 0 && (rate == 100 || kotlin.random.Random.nextInt(100) < rate)) recorder.invoke(gate, passed)
        return passed
    }
    operator fun get(wireKey: String): Boolean = gatesByKey[wireKey]?.let { get(it) } ?: false

    fun toJson() = JSONObject(values.mapKeys { it.key.wireKey })
    fun samplingJson() = JSONObject(sampling.mapKeys { it.key.wireKey })
    fun withRecorder(record: (FeatureGate, Boolean) -> Unit) = FeatureGateValues(values, sampling, record)

    companion object {
        private val gatesByKey = FeatureGate.values().associateBy { it.wireKey }
        val Defaults = FeatureGateValues(emptyMap())

        fun parse(json: JSONObject?, rates: JSONObject? = null): FeatureGateValues? {
            if (json == null) return null
            val values = mutableMapOf<FeatureGate, Boolean>()
            for (gate in FeatureGate.values()) {
                if (json.has(gate.wireKey)) values[gate] = json.opt(gate.wireKey) as? Boolean ?: return null
            }
            val sampling = values.keys.mapNotNull { gate ->
                (rates?.opt(gate.wireKey) as? Int)?.takeIf { it in 1..100 }?.let { gate to it }
            }.toMap()
            return FeatureGateValues(values, sampling)
        }
    }
}
