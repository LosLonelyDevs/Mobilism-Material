package org.mobilism.material.data

import org.junit.Assert.*
import org.junit.Test

class MobilismHostsTest {
    @Test fun eachProviderDisplaysOnlySupportedPostingHostsAndCountsMobilismEntries() {
        val supported = listOf(
            SupportedHost("rapidgator.net", "RG"), SupportedHost("rg.to", "Alias"),
            SupportedHost("send.now", "Send"), SupportedHost("sendit.cloud", "Send"),
            SupportedHost("katfile.cloud", "KatFile"), SupportedHost("filedot.sc", "Filedot"),
            SupportedHost("youtube.com", "Streaming site"), SupportedHost("fake-rg.to", "Rapidgator"),
        )
        for (provider in DebridProvider.entries) {
            val account = DebridAccount(provider, hosts = supported)
            assertEquals(listOf("Filedot", "KatFile", "Rapidgator", "Send.now", "Sendit.cloud"), account.hostNames)
            assertEquals(supported.take(6).map { it.domain }, account.postingHosts.map { it.domain })
        }
        assertEquals(14, MobilismHosts.postingDomains.values.distinct().size)
        assertTrue(MobilismHosts.debridDomains.containsAll(MobilismHosts.postingDomains.keys))
    }

    @Test fun bundledDirectoryContainsValidUniqueDomainsAndAliases() {
        val domains = MobilismHosts.domains
        assertTrue(domains.isNotEmpty())
        assertEquals(domains.distinct(), domains)
        assertTrue(domains.all { it == HostMatcher.domain(it) })
        assertTrue(domains.containsAll(listOf("rapidgator.net", "rg.to", "uploadrar.com", "uploadrar.net")))
    }

    @Test fun bundledDirectoryDoesNotGrantSupportWithoutProviderVerification() {
        val supported = listOf(SupportedHost("send.now", "Send.now"), SupportedHost("example.org", "Other"))
        val hosts = MobilismHosts.shortlist(MobilismHosts.domains, supported)
        assertEquals(listOf(SupportedHost("send.now", "Send.now")), hosts)
        val account = DebridAccount(DebridProvider.RealDebrid, configured = true, hosts = hosts, validated = true)
        assertTrue(DebridState(listOf(account), enabled = true).supporting("https://send.now/file").isEmpty())
        assertEquals(1, DebridState(listOf(account.copy(hostsVerified = true)), enabled = true).supporting("https://send.now/file").size)
        assertTrue(MobilismHosts.shortlist(MobilismHosts.domains, emptyList()).isEmpty())
    }

    @Test fun excludesUnrelatedProviderDomainsAndGroupsAliases() {
        val hosts = MobilismHosts.shortlist(
            listOf("rapidgator.net", "rg.to", "uploadrar.com"),
            listOf(
                SupportedHost("rapidgator.net", "RapidGator"), SupportedHost("rg.to", "rg.to"),
                SupportedHost("youtube.com", "YouTube"), SupportedHost("example.org", "Unrelated"),
            ),
        )
        val account = DebridAccount(DebridProvider.RealDebrid, true, hosts)
        assertEquals(listOf("Rapidgator"), account.hostNames)
        assertEquals(2, hosts.size)
        assertFalse(DebridState(listOf(account), enabled = true).supporting("https://youtube.com/example").isNotEmpty())
    }
}
