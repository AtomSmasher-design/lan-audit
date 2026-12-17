package com.lanaudit.app.data

import com.lanaudit.app.model.NetworkContextInfo
import com.lanaudit.app.model.NetworkProfile
import com.lanaudit.app.model.RouterIdentityKey
import com.lanaudit.app.model.RouterVerificationRecord

enum class RouterIdentityMatchState(val displayLabel: String) {
    EXACT_MATCH("Confirmed Router Match"),
    IP_ONLY_UNCERTAIN("Uncertain Identity (Confirm Router)"),
    HARDWARE_CHANGED("Router Hardware Changed"),
    DIFFERENT_NETWORK("Different Network — Isolated"),
    MIGRATED_REQUIRES_REVIEW("Migrated Check — Review Required"),
    NO_RECORD("Not Yet Verified")
}

data class RouterVerificationResolution(
    val matchState: RouterIdentityMatchState,
    val activeCheckedIds: Set<String>,
    val record: RouterVerificationRecord?,
    val explanation: String
)

/**
 * Strictly isolates manual router security verifications by (networkProfileId + RouterIdentityKey)
 * so Home Router A never leaks verified checks into Travel Router B, even when both share
 * an identical private gateway IP such as 192.168.1.1 (DEFECT 004 fix).
 */
object RouterIdentityMatcher {

    fun buildCurrentIdentity(
        network: NetworkContextInfo,
        gatewayMac: String?
    ): RouterIdentityKey? {
        val gwIp = network.gatewayIp?.takeIf { it.isNotBlank() } ?: return null
        return RouterIdentityKey(
            gatewayIp = gwIp,
            gatewayMac = gatewayMac?.uppercase()?.takeIf { it.isNotBlank() },
            ssid = network.wifiSsid?.takeIf { it.isNotBlank() },
            bssid = network.wifiBssid?.uppercase()?.takeIf { it.isNotBlank() }
        )
    }

    fun resolveForCurrentGateway(
        activeProfile: NetworkProfile?,
        allRecords: List<RouterVerificationRecord>,
        currentIdentity: RouterIdentityKey?,
        manualIdentityConfirmedForKey: String? = null
    ): RouterVerificationResolution {
        if (activeProfile == null || currentIdentity == null) {
            return RouterVerificationResolution(
                matchState = RouterIdentityMatchState.NO_RECORD,
                activeCheckedIds = emptySet(),
                record = null,
                explanation = "Select or save a network profile while connected to your local gateway to bind router verifications safely."
            )
        }

        val profileRecords = allRecords.filter { it.profileId == activeProfile.id }
        if (profileRecords.isEmpty()) {
            return RouterVerificationResolution(
                matchState = RouterIdentityMatchState.NO_RECORD,
                activeCheckedIds = emptySet(),
                record = null,
                explanation = "No router verification record exists for profile '${activeProfile.name}'."
            )
        }

        // 1. Exact hardware MAC match within the SAME network profile
        if (!currentIdentity.gatewayMac.isNullOrBlank()) {
            val macMatch = profileRecords.firstOrNull {
                !it.routerIdentity.gatewayMac.isNullOrBlank() &&
                    it.routerIdentity.gatewayMac.equals(currentIdentity.gatewayMac, ignoreCase = true)
            }
            if (macMatch != null) {
                return if (macMatch.migratedRequiresReview) {
                    RouterVerificationResolution(
                        matchState = RouterIdentityMatchState.MIGRATED_REQUIRES_REVIEW,
                        activeCheckedIds = emptySet(), // Never auto-credit uncertain migrated items
                        record = macMatch,
                        explanation = "Previous router checks were migrated from an older version and must be reviewed before counting towards this router's score."
                    )
                } else {
                    RouterVerificationResolution(
                        matchState = RouterIdentityMatchState.EXACT_MATCH,
                        activeCheckedIds = macMatch.checkedIds,
                        record = macMatch,
                        explanation = "Matched router hardware MAC (${currentIdentity.gatewayMac}) on profile '${activeProfile.name}'."
                    )
                }
            }

            // Same profile & same IP, but stored record had a DIFFERENT hardware MAC -> Router replaced or different router!
            val sameIpDifferentMac = profileRecords.firstOrNull {
                it.routerIdentity.gatewayIp == currentIdentity.gatewayIp &&
                    !it.routerIdentity.gatewayMac.isNullOrBlank() &&
                    !it.routerIdentity.gatewayMac.equals(currentIdentity.gatewayMac, ignoreCase = true)
            }
            if (sameIpDifferentMac != null) {
                return RouterVerificationResolution(
                    matchState = RouterIdentityMatchState.HARDWARE_CHANGED,
                    activeCheckedIds = emptySet(),
                    record = sameIpDifferentMac,
                    explanation = "Gateway IP (${currentIdentity.gatewayIp}) matches '${activeProfile.name}', but hardware MAC changed (${sameIpDifferentMac.routerIdentity.gatewayMac} -> ${currentIdentity.gatewayMac}). Previous verifications were not inherited; re-verify the new router."
                )
            }
        }

        // 2. Match by same profile + same gateway IP + same SSID (when MAC unavailable, e.g., without Shizuku)
        val sameIpRecord = profileRecords.firstOrNull { it.routerIdentity.gatewayIp == currentIdentity.gatewayIp }
        if (sameIpRecord != null) {
            if (sameIpRecord.migratedRequiresReview) {
                return RouterVerificationResolution(
                    matchState = RouterIdentityMatchState.MIGRATED_REQUIRES_REVIEW,
                    activeCheckedIds = emptySet(),
                    record = sameIpRecord,
                    explanation = "Migrated router checks from v2.0.0 require review before being applied to '${activeProfile.name}'."
                )
            }

            val storedSsid = sameIpRecord.routerIdentity.ssid
            val currSsid = currentIdentity.ssid
            if (!storedSsid.isNullOrBlank() && !currSsid.isNullOrBlank()) {
                if (!storedSsid.equals(currSsid, ignoreCase = true)) {
                    return RouterVerificationResolution(
                        matchState = RouterIdentityMatchState.DIFFERENT_NETWORK,
                        activeCheckedIds = emptySet(),
                        record = sameIpRecord,
                        explanation = "Connected SSID ('$currSsid') differs from profile '${activeProfile.name}' ('$storedSsid') even though gateway IP (${currentIdentity.gatewayIp}) is identical. Checks are isolated."
                    )
                }
                // Same profile + same IP + same SSID (covers Mesh Wi-Fi BSSID roaming cleanly!)
                return RouterVerificationResolution(
                    matchState = RouterIdentityMatchState.EXACT_MATCH,
                    activeCheckedIds = sameIpRecord.checkedIds,
                    record = sameIpRecord,
                    explanation = "Matched profile '${activeProfile.name}', SSID '$currSsid', and gateway ${currentIdentity.gatewayIp}."
                )
            }

            // Neither MAC nor SSID could confirm identity — require manual confirmation before applying!
            val confirmationToken = "${activeProfile.id}|${currentIdentity.gatewayIp}"
            if (manualIdentityConfirmedForKey == confirmationToken || sameIpRecord.manualIdentityConfirmed) {
                return RouterVerificationResolution(
                    matchState = RouterIdentityMatchState.EXACT_MATCH,
                    activeCheckedIds = sameIpRecord.checkedIds,
                    record = sameIpRecord,
                    explanation = "Router identity manually confirmed by owner for '${activeProfile.name}' (${currentIdentity.gatewayIp})."
                )
            }
            return RouterVerificationResolution(
                matchState = RouterIdentityMatchState.IP_ONLY_UNCERTAIN,
                activeCheckedIds = emptySet(),
                record = sameIpRecord,
                explanation = "Gateway IP ${currentIdentity.gatewayIp} matches '${activeProfile.name}', but neither MAC (Shizuku) nor SSID (Location permission) is available to confirm this is the same physical router. Confirm router identity manually to load previous checks."
            )
        }

        return RouterVerificationResolution(
            matchState = RouterIdentityMatchState.NO_RECORD,
            activeCheckedIds = emptySet(),
            record = null,
            explanation = "No router verification record matches gateway ${currentIdentity.gatewayIp} under profile '${activeProfile.name}'."
        )
    }
}
