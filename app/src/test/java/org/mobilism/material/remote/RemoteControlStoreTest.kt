package org.mobilism.material.remote

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.ApiRequestLimits
import org.mobilism.material.data.AppNotice
import org.mobilism.material.data.RemoteAppConfig
import org.mobilism.material.data.NoticeAudience

class RemoteControlStoreTest {
    @Test fun foregroundAndBackgroundShareOneAutomaticCheckPerInterval() = runBlocking {
        for ((override, expected) in listOf(null to 4, 15 to 96, 1440 to 1)) {
            val requests = mutableListOf<Long>()
            var time = 0L
            val store = RemoteControlStore({
                requests += time
                if (override == null) RemoteAppConfig()
                else RemoteAppConfig(ApiRequestLimits.Defaults.copy(noticePollIntervalMinutes = override))
            }, now = { time }, wallTime = { time })
            while (time < 86_400_000L) {
                if (time % 900_000L == 0L) store.refresh(background = true)
                store.refresh()
                time += 30_000L
            }
            val minutes = override ?: 360
            assertEquals((0 until expected).map { it * minutes * 60_000L }, requests)
        }
    }

    @Test fun changingAndClearingThePublishedIntervalReschedulesTheWorker() = runBlocking {
        var time = 0L
        var override = 15
        val scheduled = mutableListOf<Int>()
        val store = RemoteControlStore({
            RemoteAppConfig(ApiRequestLimits.Defaults.copy(noticePollIntervalMinutes = override))
        }, now = { time }, reschedule = { scheduled += it })
        store.refresh()
        override = 1440
        time += 15 * 60_000L
        store.refresh()
        override = ApiRequestLimits.Defaults.noticePollIntervalMinutes
        time += 15 * 60_000L
        store.refresh()
        assertEquals(1440, store.pollIntervalMinutes)
        store.refresh(force = true)
        time += ApiRequestLimits.Defaults.noticePollIntervalMs
        store.refresh()
        assertEquals(listOf(15, 1440, 360), scheduled)
    }

    @Test fun coldWorkersShareCooldownAndForegroundCanRestoreMemoryOnlyControls() = runBlocking {
        var plan = NoticePollPlan()
        var time = 0L
        var calls = 0
        var offline = false
        fun launchStore() = RemoteControlStore({
            calls++
            if (offline) error("offline")
            RemoteAppConfig(ApiRequestLimits.Defaults.copy(noticePollIntervalMinutes = 15))
        }, now = { time }, wallTime = { time }, initialPoll = plan, savePoll = { plan = it })
        launchStore().refresh()
        time += 30_000L
        val restarted = launchStore()
        restarted.refresh(background = true)
        assertEquals(1, calls)
        assertFalse(restarted.hasConfiguration)
        restarted.refresh()
        assertTrue(restarted.hasConfiguration)
        assertEquals(2, calls)
        offline = true
        time += 15 * 60_000L
        launchStore().refresh(background = true)
        assertEquals(3, calls)
        time += 14_999L
        launchStore().refresh(force = true)
        launchStore().refresh()
        assertEquals(3, calls)
        time++
        offline = false
        val manual = launchStore()
        manual.refresh(force = true)
        assertTrue(manual.hasConfiguration)
        assertEquals(4, calls)
    }

    @Test fun failedAutomaticCheckFallsBackAndRemainsThrottledAcrossRestarts() = runBlocking {
        var plan = NoticePollPlan(minutes = 15)
        var calls = 0
        var time = 0L
        fun launchStore() = RemoteControlStore({ calls++; error("offline") },
            now = { time }, wallTime = { time }, initialPoll = plan, savePoll = { plan = it })
        launchStore().refresh(background = true)
        assertEquals(360, plan.minutes)
        time += ApiRequestLimits.Defaults.noticePollIntervalMs - 1
        launchStore().refresh(background = true)
        launchStore().refresh()
        assertEquals(1, calls)
        time++
        launchStore().refresh(background = true)
        assertEquals(2, calls)
    }

    @Test fun leavingForegroundDuringARequestStillPopulatesTheSharedStore() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<RemoteAppConfig>()
        var calls = 0
        val store = RemoteControlStore({
            calls++
            started.complete(Unit)
            response.await()
        })
        val foreground = launch { store.refresh() }
        started.await()
        foreground.cancel()
        store.refresh(background = true)
        response.complete(RemoteAppConfig())
        foreground.join()
        store.refresh()
        assertTrue(store.hasConfiguration)
        assertEquals(1, calls)
    }

    @Test fun remoteHeadersUseShippedFallbackBeforeFetchAfterFailureAndAtExpiry() = runBlocking {
        var time = 1000L
        var fail = false
        val rule = org.mobilism.material.data.UserAgentRule("header", "Header", true, false,
            setOf("0.1.22"), "MobilismClient", setOf(403))
        val store = RemoteControlStore({ if (fail) error("offline") else RemoteAppConfig(userAgentRules = listOf(rule)) },
            now = { time }, installedVersion = "0.1.22")
        assertNull(store.userAgentPolicy.prefix())
        store.refresh(); assertNull(store.userAgentPolicy.prefix())
        assertTrue(store.userAgentPolicy.response(403)); assertEquals("MobilismClient", store.userAgentPolicy.prefix())
        time += store.maxConfigAgeMs; assertNull(store.userAgentPolicy.prefix())
        store.refresh(); assertNull(store.userAgentPolicy.prefix())
        store.userAgentPolicy.response(403); fail = true; time += ApiRequestLimits.Defaults.noticePollIntervalMs; store.refresh()
        fail = false; time += ApiRequestLimits.Defaults.noticePollIntervalMs; store.refresh()
        assertNull(store.userAgentPolicy.prefix())
    }

    @Test fun fetchingDoesNotClaimTheNoticeWasRendered() = runBlocking {
        val events = mutableListOf<org.mobilism.material.data.DiagnosticEvent>()
        val target = notice()
        val store = RemoteControlStore({ RemoteAppConfig(notices = listOf(target)) },
            diagnostics = org.mobilism.material.data.DiagnosticLogger { events.add(it) })
        store.refresh(); assertTrue(events.isEmpty())
        store.rendered(target)
        store.dismiss(target)
        assertEquals(listOf(org.mobilism.material.data.DiagnosticPhase.Rendered,
            org.mobilism.material.data.DiagnosticPhase.Dismissed), events.map { it.phase })
        assertTrue(events.all { it.noticeKey == target.dismissalKey })
    }

    @Test fun deviceDeliveryUsesTheSameIdentityAudienceScheduleAndExpiryAsNotices() = runBlocking {
        var time = 1000L
        var wall = 1000L
        val target = notice().copy(deviceNotification = true, startsAt = 2000L, endsAt = 4000L,
            audience = NoticeAudience.Users(setOf(NoticeAudience.usernameHash("alice"))))
        var offered = emptyList<AppNotice>()
        var account: String? = null
        val store = RemoteControlStore({ RemoteAppConfig(notices = listOf(target)) }, now = { time }, wallTime = { wall },
            syncNotifications = { who, notices -> account = who; offered = notices })
        store.refresh(); assertNull(account); assertTrue(offered.isEmpty())
        store.accountChanged("alice"); assertTrue(offered.isEmpty())
        wall = 2000; store.tick(); assertEquals(listOf(target), offered)
        assertEquals(NoticeAudience.usernameHash("alice"), account)
        store.dismiss(target); assertEquals(listOf(target), offered)
        store.accountChanged("bob"); assertTrue(offered.isEmpty())
        store.accountChanged("alice"); wall = 4000; store.tick(); assertTrue(offered.isEmpty())
        wall = 2000; time += store.maxConfigAgeMs; store.tick(); assertTrue(offered.isEmpty())
    }

    @Test fun notificationTapCanReopenDismissedNoticeButCannotBypassRulesOrRequiredUpdates() = runBlocking {
        var config = RemoteAppConfig(notices = listOf(notice()))
        var time = 1000L
        val store = RemoteControlStore({ config }, installedCode = 21, now = { time })
        val alice = NoticeAudience.usernameHash("alice")
        store.openNotice(alice, "test")
        store.refresh(); store.accountChanged("alice")
        store.dismiss(notice()); assertNull(store.notice.value)
        store.openNotice(alice, "test"); assertEquals("test", store.notice.value?.id)
        store.dismiss(notice()); assertNull(store.notice.value)
        store.openNotice(NoticeAudience.usernameHash("bob"), "test"); assertNull(store.notice.value)
        config = RemoteAppConfig(notices = listOf(notice().copy(enabled = false)))
        time += 15000; store.refresh(true); store.openNotice(alice, "test"); assertNull(store.notice.value)
        config = RemoteAppConfig(notices = listOf(notice(), notice("required", "required")))
        time += 15000; store.refresh(true); store.openNotice(alice, "test")
        assertEquals("required", store.notice.value?.id)
    }

    @Test fun targetedForceUpdateWaitsForIdentityAndClearsOnSignOutOrAccountSwitch() = runBlocking {
        val target = notice(mode = "required").copy(audience = NoticeAudience.Group(true, listOf(
            NoticeAudience.Users(setOf(NoticeAudience.usernameHash("alice"))), NoticeAudience.Versions(setOf("0.1.20")))))
        val store = RemoteControlStore({ RemoteAppConfig(notices = listOf(target)) }, installedCode = 21, installedVersion = "0.1.20")
        store.refresh(); assertNull(store.notice.value)
        store.accountChanged("alice", known = false); assertNull(store.notice.value)
        store.accountChanged("alice"); assertEquals(target, store.notice.value)
        store.accountChanged("bob"); assertNull(store.notice.value)
        store.accountChanged("alice"); assertEquals(target, store.notice.value)
        store.accountChanged(null); assertNull(store.notice.value)
        val otherVersion = RemoteControlStore({ RemoteAppConfig(notices = listOf(target)) }, installedCode = 22, installedVersion = "0.1.21")
        otherVersion.accountChanged("alice"); otherVersion.refresh(); assertNull(otherVersion.notice.value)
    }

    @Test fun dismissalOfASelectedNoticeDoesNotDismissItForAnotherAccount() = runBlocking {
        val target = notice().copy(audience = NoticeAudience.Users(setOf("alice", "bob").map(NoticeAudience::usernameHash).toSet()))
        val store = RemoteControlStore({ RemoteAppConfig(notices = listOf(target)) })
        store.accountChanged("alice"); store.refresh(); store.dismiss(target); assertNull(store.notice.value)
        store.accountChanged("bob"); assertEquals(target, store.notice.value)
        store.accountChanged("alice"); assertNull(store.notice.value)
    }

    private fun notice(id: String = "test", mode: String = "notice", frequency: String = "once") =
        AppNotice(id, "Title", "Message", mode, frequency, true, null, null, 1, null,
            if (mode == "required") 30 else null, null, null)

    @Test fun startupFailuresAndExpiredValuesAlwaysUseHardcodedDefaults() = runBlocking {
        var time = 1000L
        var fail = false
        val remote = ApiRequestLimits.Defaults.copy(searchSpacingMs = 10000, followBatchSize = 8,
            followAppIntervalMs = 3_600_000, followAttemptIntervalMs = 1_800_000)
        val store = RemoteControlStore({ if (fail) error("offline") else RemoteAppConfig(remote, listOf(notice())) },
            installedCode = 21, now = { time })
        assertEquals(ApiRequestLimits.Defaults, store.limits)
        assertEquals(ApiRequestLimits.Defaults, store.limitsState.value)
        store.refresh()
        assertEquals(remote, store.limits)
        assertEquals(remote, store.limitsState.value)
        time += store.maxConfigAgeMs
        assertEquals(ApiRequestLimits.Defaults, store.limits)
        store.tick(); assertNull(store.notice.value)
        assertEquals(ApiRequestLimits.Defaults, store.limitsState.value)
        store.refresh(); assertEquals(remote, store.limits)
        time += ApiRequestLimits.Defaults.noticePollIntervalMs; fail = true; store.refresh()
        assertEquals(ApiRequestLimits.Defaults, store.limits); assertNull(store.notice.value)
        assertEquals(ApiRequestLimits.Defaults, store.limitsState.value)
    }

    @Test fun requiredUpdatesTakePriorityIgnoreDismissalAndCanBeRevoked() = runBlocking {
        var time = 1000L
        var config = RemoteAppConfig(notices = listOf(notice(), notice("required", "required")))
        val store = RemoteControlStore({ config }, installedCode = 21, now = { time })
        store.refresh(); assertEquals("required", store.notice.value?.id)
        store.dismiss(store.notice.value!!); assertEquals("required", store.notice.value?.id)
        config = RemoteAppConfig(); time += 15_000; store.refresh(force = true)
        assertNull(store.notice.value)
        val current = RemoteControlStore({ RemoteAppConfig(notices = listOf(notice(mode = "required"))) }, installedCode = 30)
        current.refresh(); assertNull(current.notice.value)
    }

    @Test fun dismissalPersistsOnceButOtherFrequenciesRespectTheirLifecycle() = runBlocking {
        var saved = emptySet<String>()
        val config = RemoteAppConfig(notices = listOf(notice()))
        val first = RemoteControlStore({ config }, saveDismissed = { saved = it })
        first.refresh(); first.dismiss(first.notice.value!!); first.foreground(); assertNull(first.notice.value)
        val restarted = RemoteControlStore({ config }, readDismissed = { saved })
        restarted.refresh(); assertNull(restarted.notice.value)
        for (frequency in listOf("launch", "always")) {
            val store = RemoteControlStore({ RemoteAppConfig(notices = listOf(notice(frequency = frequency))) })
            store.refresh(); store.dismiss(store.notice.value!!); store.tick(); assertNull(store.notice.value)
            store.foreground(); assertEquals(frequency == "always", store.notice.value != null)
        }
    }

    @Test fun scheduleChangesWhileOpenWithoutAnotherFetch() = runBlocking {
        var wall = 1000L
        val store = RemoteControlStore({ RemoteAppConfig(notices = listOf(notice().copy(startsAt = 2000, endsAt = 3000))) }, wallTime = { wall })
        store.refresh(); assertNull(store.notice.value)
        wall = 2000; store.tick(); assertNotNull(store.notice.value)
        wall = 3000; store.tick(); assertNull(store.notice.value)
    }

    @Test fun failedRequestsAreThrottledAndUpdatedTextShowsAgain() = runBlocking {
        var time = 1000L; var calls = 0; var message = "one"
        val store = RemoteControlStore({ calls++; RemoteAppConfig(notices = listOf(notice().copy(message = message))) }, now = { time })
        store.refresh(); store.dismiss(store.notice.value!!)
        repeat(10) { store.refresh() }; assertEquals(1, calls)
        message = "two"; time += ApiRequestLimits.Defaults.noticePollIntervalMs; store.refresh()
        assertEquals("two", store.notice.value?.message)
    }
}
