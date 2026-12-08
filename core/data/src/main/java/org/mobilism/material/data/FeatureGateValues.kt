package org.mobilism.material.data

import org.json.JSONObject

data class GateRequest(val usernameHash: String?)

class FeatureGateValues private constructor(private val values: Map<FeatureGate, Boolean>) {
    operator fun get(gate: FeatureGate): Boolean = values[gate] ?: gate.fallback

    fun toJson() = JSONObject(values.mapKeys { it.key.wireKey })

    companion object {
        val Defaults = FeatureGateValues(emptyMap())

        fun parse(json: JSONObject?): FeatureGateValues? {
            if (json == null) return null
            val values = mutableMapOf<FeatureGate, Boolean>()
            for (gate in FeatureGate.values()) {
                if (json.has(gate.wireKey)) values[gate] = json.opt(gate.wireKey) as? Boolean ?: return null
            }
            return FeatureGateValues(values)
        }
    }
}
