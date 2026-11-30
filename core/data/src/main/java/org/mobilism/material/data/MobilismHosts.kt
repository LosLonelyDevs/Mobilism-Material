package org.mobilism.material.data

internal object MobilismHosts {
    // Android posting rules (topic 85500) link to these 14 hosts (topic 1405937).
    // Rapidgator and ZincDrive each have two listed domains. Checked 2026-11-30.
    val postingDomains = listOf(
        "uploadrar.com", "sendit.cloud", "rapidgator.net", "rg.to", "filedot.sc",
        "devuploads.com", "10drives.com", "vikingfile.com", "send.now", "cloudfam.io",
        "zincdrive.com", "zdrive.to", "zipyshare.com", "upfilesgo.com", "up-4ever.net", "katfile.cloud",
    ).associateWith(HostMatcher::displayName)

    // From https://forum.mobilism.org/filehosts.xml, checked 2026-10-24.
    // Mobilism Premium uses this fallback when its live catalog is unavailable.
    val domains: List<String> = listOf(
        "rapidgator.net", "rg.to", "uploadrar.com", "uploadrar.net",
        "upfiles.com", "upfilesgo.com", "sendit.cloud", "filedot.to", "filedot.pw",
        "devuploads.com", "10drives.com", "uploda.sh", "vikingfile.com", "send.now",
        "cloudfam.io", "zincdrive.com", "zdrive.to", "zipyshare.com", "up-4ever.net",
    )

    // Preserve working mirrors from older releases when checking Real-Debrid and MegaDebrid.
    val debridDomains = (domains + postingDomains.keys).distinct()

    fun shortlist(domains: List<String>, supported: List<SupportedHost>): List<SupportedHost> =
        domains.mapNotNull { domain ->
            val match = supported.firstOrNull { HostMatcher.matches(domain, it.domain) }
                ?: return@mapNotNull null
            val knownName = HostMatcher.displayName(domain)
            SupportedHost(domain, if (knownName == domain) match.name else knownName)
        }.distinctBy { it.domain }
}
