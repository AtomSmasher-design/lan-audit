package com.lanaudit.app.shizuku

import com.lanaudit.app.network.ArpTableReader

data class MacLookup(
    val busy: Boolean = false,
    val count: Int = 0,
    val gatewayAddress: String? = null,
    val message: String = "Shizuku authorised. MAC access has not been tested."
) {
    override fun toString() = "MacLookup(busy=$busy, count=$count)"
    companion object {
        fun result(raw: String?, gateway: String?, compatibility: Boolean, failure: String): MacLookup {
            if (raw == null) return MacLookup(message = "$failure. Compatibility read also failed. Check Shizuku and retry.")
            val rows = ArpTableReader.parseCombinedNeighborOutput(raw)
            val path = if (compatibility) "Shizuku compatibility read" else "Shizuku"
            if (rows.isEmpty()) return MacLookup(message = "$path read no usable IPv4 MACs. Connect to Wi-Fi and scan again.")
            val detail = when {
                gateway.isNullOrBlank() -> "No gateway selected"
                rows.containsKey(gateway) -> "Gateway MAC found"
                else -> "Gateway MAC missing"
            }
            val unit = if (rows.size == 1) "IPv4 entry" else "IPv4 entries"
            return MacLookup(count = rows.size, gatewayAddress = gateway?.let { rows[it] }, message = "$path · Last check: ${rows.size} $unit with MACs. $detail.")
        }
    }
}
