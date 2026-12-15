package org.mobilism.material.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.ApiRequestLimits
import org.mobilism.material.data.FeatureGate
import org.mobilism.material.data.GateRequest
import org.mobilism.material.data.NoticeAudience
import org.mobilism.material.data.RemoteAppConfig

class FeatureGateTest {
    private val snow = FeatureGate.SnowBackground

    @Test fun infiniteScrollRequiresExplicitPass() {
        val gate = FeatureGate.InfiniteScroll
        assertEquals("infinite_scroll", gate.wireKey)
        assertFalse(org.mobilism.material.data.FeatureGateValues.Defaults[gate])
        fun read(value: String) = RemoteAppConfig.parse(
            """{"schema":2,"gateValues":{"infinite_scroll":$value}}""", true).gateValues?.get(gate)
        assertTrue(read("true") == true)
        assertFalse(read("false") == true)
        assertFalse(read("1") == true)
    }

    @Test fun debridLinkPremiumRequiresExplicitPass() {
        val gate = FeatureGate.DebridLinkPremiumEnabled
        assertEquals("debrid_link_premium_enabled", gate.wireKey)
        assertFalse(org.mobilism.material.data.FeatureGateValues.Defaults[gate])
        val enabled = RemoteAppConfig.parse(
            """{"schema":2,"gateValues":{"debrid_link_premium_enabled":true}}""", true).gateValues
        assertTrue(enabled?.get(gate) == true)
    }
    private val day = 86_400_000L

    @Test fun cachedSamplingCountsEachReadAtFullRateAndDefaultsToOff() {
        val disk = mutableMapOf<String, String>()
        val checks = mutableListOf<Boolean>()
        fun cache() = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, recordCheck = { _, passed -> checks += passed })
        val gates = cache()
        gates.accountChanged(null, true)
        val request = gates.beginIfDue()!!
        fun value(rate: Int) = RemoteAppConfig.parse("""{"schema":2,"gateValues":{"f1":false},"gateSampling":{"f1":$rate}}""", true).gateValues!!
        gates.accept(request, value(100))
        assertFalse(gates.values.value[snow])
        val restart = cache().apply { accountChanged(null, true) }
        assertFalse(restart.values.value["f1"])
        restart.accept(request, value(0))
        assertFalse(restart.values.value[snow])
        assertEquals(listOf(false, false), checks)
    }

    @Test fun dailyValuesPiggybackSurviveRestartsAndOnlyChangeAfterAValidResponse() = runBlocking {
        val disk = mutableMapOf<String, String>()
        val requests = mutableListOf<GateRequest?>()
        var time = 1_000L
        var payload = """{"schema":2,"gateValues":{"${snow.wireKey}":true}}"""
        fun launch() = RemoteControlStore({ request ->
            requests += request
            RemoteAppConfig.parse(if (request == null) """{"schema":2}""" else payload, request != null)
        }, now = { time }, gates = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, { time }))
        val first = launch()
        first.accountChanged("  Ａlice  ")
        assertFalse(first.featureGates.value[snow])
        first.refresh()
        assertEquals(GateRequest(NoticeAudience.usernameHash("alice")), requests.single())
        assertTrue(first.featureGates.value[snow])
        assertTrue(first.featureGates.value["f1"])
        assertFalse(first.featureGates.value["unregistered_gate"])
        val next = launch()
        next.accountChanged("ALICE")
        assertTrue(next.featureGates.value[snow])
        next.refresh()
        assertNull(requests.last())
        time += day
        payload = "network failure"
        next.refresh()
        assertNotNull(requests.last())
        assertTrue(next.featureGates.value[snow])
        time += ApiRequestLimits.Defaults.noticePollIntervalMs
        next.refresh()
        assertNull(requests.last())
        assertTrue(next.featureGates.value[snow])
        time += day
        payload = """{"schema":2,"gateValues":{"${snow.wireKey}":false}}"""
        next.refresh()
        assertFalse(next.featureGates.value[snow])
        assertFalse(disk.toString().contains("alice", ignoreCase = true))
    }

    @Test fun lateResponsesCannotLeakToANewAccountOrGuest() {
        val disk = mutableMapOf<String, String>()
        val cache = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, { 1000 })
        cache.accountChanged(null, false)
        assertNull(cache.beginIfDue())
        cache.accountChanged("Alice", true)
        val alice = checkNotNull(cache.beginIfDue())
        cache.accountChanged("Bob", true)
        val on = RemoteAppConfig.parse("""{"schema":2,"gateValues":{"${snow.wireKey}":true}}""", true).gateValues!!
        cache.accept(alice, on)
        assertFalse(cache.values.value[snow])
        cache.accountChanged(null, true)
        assertEquals(GateRequest(null), cache.beginIfDue())
        assertFalse(cache.values.value[snow])
        cache.accountChanged("Alice", true)
        assertTrue(cache.values.value[snow])
        assertNull(cache.beginIfDue())
        assertNull(RemoteAppConfig.parse("""{"schema":2,"gateValues":{"${snow.wireKey}":"true"}}""", true).gateValues)
        val cleared = RemoteAppConfig.parse("""{"schema":2,"gateValues":{"FutureGate":true}}""", true).gateValues!!
        cache.accept(alice, cleared)
        assertEquals(snow.fallback, cache.values.value[snow])
    }
}
