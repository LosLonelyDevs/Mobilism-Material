package org.mobilism.material.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.ApiRequestLimits
import org.mobilism.material.data.AuthState
import org.mobilism.material.data.FeatureGate
import org.mobilism.material.data.GateRequest
import org.mobilism.material.data.NoticeAudience
import org.mobilism.material.data.RemoteAppConfig

class FeatureGateTest {
    private val snow = FeatureGate.SnowBackground

    @Test fun batchDownloadsRequireTheirOwnGate() {
        val gate = FeatureGate.BatchDownloadsEnabled
        assertEquals("batch_downloads_enabled", gate.wireKey)
        assertFalse(org.mobilism.material.data.FeatureGateValues.Defaults[gate])
        fun passes(value: Boolean) = RemoteAppConfig.parse(
            """{"schema":2,"gateValues":{"batch_downloads_enabled":$value,"show_release_overview_first":${!value}}}""",
            true).gateValues?.get(gate) == true
        assertTrue(passes(true))
        assertFalse(passes(false))
    }

    @Test fun releaseOverviewRequiresExplicitPass() {
        val gate = FeatureGate.ShowReleaseOverviewFirst
        assertEquals("show_release_overview_first", gate.wireKey)
        assertFalse(org.mobilism.material.data.FeatureGateValues.Defaults[gate])
        fun passes(value: String) = RemoteAppConfig.parse(
            """{"schema":2,"gateValues":{"show_release_overview_first":$value}}""", true).gateValues?.get(gate) == true
        assertTrue(passes("true"))
        assertFalse(passes("false"))
        assertFalse(passes("1"))
    }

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

    @Test fun staleEmergencyResponseCannotAcknowledgeANewerSignal() = runBlocking {
        var time = 1_000L
        var version = 4
        val store = RemoteControlStore({
            RemoteAppConfig.parse("""{"schema":2,"gateValues":{"f1":true}}""", true).copy(gateVersion = version)
        }, gates = FeatureGateCache(now = { time }))
        store.accountChanged("Alice")
        store.syncGates(5)
        assertFalse(store.featureGates.value[snow])
        time += 300_000
        version = 5
        store.syncGates(5)
        assertTrue(store.featureGates.value[snow])
    }

    @Test fun replacingAppRefreshesOnceBeforeDailyAndNoticeDeadlines() = runBlocking {
        for (user in listOf(null, "Alice")) {
            val disk = mutableMapOf<String, String>()
            val calls = mutableListOf<GateRequest?>()
            var plan = NoticePollPlan()
            var time = 1_000L
            var installation = "1.0/1/36/1000"
            var enabled = false
            var online = true
            fun start() = RemoteControlStore({ request ->
                calls += request
                RemoteAppConfig.parse("""{"schema":2,"gateValues":{"infinite_scroll":$enabled}}""", true)
                    .copy(gateVersion = 4)
            }, now = { time }, wallTime = { time }, initialPoll = plan, savePoll = { plan = it },
                gates = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, { time }, installation),
                hasNetwork = { online }
            ).also { it.accountChanged(user) }
            val first = start()
            first.refresh()
            first.syncGates(4)
            assertFalse(first.featureGates.value[FeatureGate.InfiniteScroll])
            time += 60_000
            installation = if (user == null) "1.0/1/36/61000" else "1.1/2/36/61000"
            enabled = true
            val updated = start()
            updated.syncGates(0)
            online = false
            updated.refresh()
            assertEquals(1, calls.size)
            online = true
            kotlinx.coroutines.coroutineScope {
                if (user == null) launch { updated.syncGates(4) }
                launch { updated.refresh(background = true) }
                launch { updated.refresh() }
                launch { updated.syncGates(4) }
            }
            assertTrue(updated.featureGates.value[FeatureGate.InfiniteScroll])
            val subject = GateRequest(user?.let(NoticeAudience::usernameHash))
            assertEquals(listOf(subject, subject), calls)
            val restart = start()
            restart.refresh(background = true)
            assertEquals(2, calls.size)
            assertTrue(restart.featureGates.value[FeatureGate.InfiniteScroll])
            time += day - 1
            restart.refresh()
            assertNull(calls.last())
            time++
            start().refresh()
            assertEquals(subject, calls.last())
            assertEquals(4, calls.size)
        }
    }

    @Test fun replacementHonorsRetryAfterAndThenBypassesFailedPollCooldown() = runBlocking {
        val disk = mutableMapOf<String, String>()
        var time = 1_000L
        fun cache(version: String) = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, { time }, version)
        val old = cache("old")
        old.accountChanged(null, true)
        old.deferSync(checkNotNull(old.beginIfDue()), 600_000L)
        val calls = mutableListOf<GateRequest?>()
        val store = RemoteControlStore({ calls += it; RemoteAppConfig() },
            gates = cache("new"), now = { time }, wallTime = { time },
            initialPoll = NoticePollPlan(lastAttempt = time, succeeded = false))
        store.accountChanged(null)
        time += 599_999
        store.refresh(background = true)
        assertTrue(calls.isEmpty())
        time++
        store.refresh(background = true)
        assertEquals(GateRequest(null), calls.single())
    }

    @Test fun emergencySyncCoalescesAndKeepsDailyDeadline() = runBlocking {
        val disk = mutableMapOf<String, String>()
        val calls = mutableListOf<GateRequest?>()
        var time = 1_000L
        var version = 0
        fun store() = RemoteControlStore({ request ->
            calls += request
            RemoteAppConfig.parse("""{"schema":2,"gateValues":{"f1":${version > 0}}}""", true)
                .copy(gateVersion = version)
        }, now = { time }, gates = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, { time }))
        val app = store()
        app.accountChanged("Alice")
        app.refresh()
        time += day / 2
        version = 3
        kotlinx.coroutines.coroutineScope {
            repeat(10) { launch { app.syncGates(3) } }
        }
        assertEquals(2, calls.size)
        assertTrue(app.featureGates.value[snow])
        val restart = store()
        restart.accountChanged("Alice")
        restart.syncGates(2)
        restart.syncGates(3)
        assertEquals(2, calls.size)
        time += day / 2
        restart.refresh()
        assertEquals(3, calls.size)
        assertNotNull(calls.last())
        restart.accountChanged(null)
        restart.syncGates(3)
        assertEquals(GateRequest(null), calls.last())
        assertEquals(4, calls.size)
    }

    @Test fun failedSyncDoesNotAcknowledgeVersionOrLoopOnItsOwnHeader() = runBlocking {
        var time = 1_000L
        var calls = 0
        val store = RemoteControlStore({
            when (++calls) {
                1 -> throw org.mobilism.material.data.ConfigFetchException(600_000)
                2 -> RemoteAppConfig(gateVersion = 2)
                else -> RemoteAppConfig.parse("""{"schema":2,"gateValues":{"f1":true}}""", true).copy(gateVersion = 2)
            }
        }, gates = FeatureGateCache(now = { time }))
        store.syncGates(2)
        assertEquals(0, calls)
        store.accountChanged("Alice")
        store.syncGates(0)
        time += 300_000
        store.syncGates(2)
        assertEquals(1, calls)
        time += 300_000
        store.syncGates(2)
        store.syncGates(2)
        assertEquals(2, calls)
        assertFalse(store.featureGates.value[snow])
        time += 300_000
        store.syncGates(2)
        store.syncGates(2)
        assertTrue(store.featureGates.value[snow])
        assertEquals(3, calls)
    }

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

    @Test fun delayedWorkerUsesCurrentLoginEvenAfterSwitchAndLogout() = runBlocking {
        val auth = MutableStateFlow<AuthState>(AuthState.SignedIn("Alice"))
        val disk = mutableMapOf<String, String>()
        val alice = GateRequest(NoticeAudience.usernameHash("alice"))
        val calls = mutableListOf<GateRequest?>()
        val store = RemoteControlStore({ request ->
            calls += request
            RemoteAppConfig.parse("""{"schema":2,"gateValues":{"f1":${request == alice}}}""", true)
        }, gates = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, clientVersion = "1"))
        store.syncAccount(auth)
        store.refresh()
        assertTrue(store.featureGates.value[snow])
        val worker = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            store.syncAccount(auth)
            store.refresh(background = true)
        }
        auth.value = AuthState.SignedIn("Bob")
        store.syncAccount(auth)
        store.syncGates(0)
        assertEquals(GateRequest(NoticeAudience.usernameHash("bob")), calls.last())
        worker.join()
        assertFalse(store.featureGates.value[snow])
        auth.value = AuthState.SignedOut
        store.syncAccount(auth)
        store.syncGates(0)
        assertFalse(store.featureGates.value[snow])
        assertEquals(GateRequest(null), calls.last())
        auth.value = AuthState.SignedIn(" ALICE ")
        store.syncAccount(auth)
        store.syncGates(0)
        assertTrue(store.featureGates.value[snow])
        assertEquals(3, calls.size)
    }

    @Test fun anotherAccountsPollCannotDelayAnOverdueCheck() = runBlocking {
        val disk = mutableMapOf<String, String>()
        var time = 1_000L
        var online = true
        val calls = mutableListOf<GateRequest?>()
        val store = RemoteControlStore({ request ->
            calls += request
            RemoteAppConfig.parse("""{"schema":2,"gateValues":{"f1":${calls.size == 1}}}""", true)
                .copy(gateVersion = 1)
        }, now = { time }, wallTime = { time }, hasNetwork = { online },
            gates = FeatureGateCache(disk::get, { k, v -> disk[k] = v }, { time }, "1"))
        store.accountChanged("Alice")
        store.refresh()
        time += day - 1
        store.accountChanged("Bob")
        store.refresh()
        store.accountChanged("Alice")
        store.syncGates(1)
        assertEquals(2, calls.size)
        assertTrue(store.featureGates.value[snow])
        time++
        online = false
        store.refresh()
        assertEquals(2, calls.size)
        online = true
        store.refresh(background = true)
        store.syncGates(1)
        store.refresh()
        assertEquals(3, calls.size)
        assertEquals(GateRequest(NoticeAudience.usernameHash("alice")), calls.last())
        assertFalse(store.featureGates.value[snow])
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
