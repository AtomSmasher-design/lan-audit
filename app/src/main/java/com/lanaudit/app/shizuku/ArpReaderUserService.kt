package com.lanaudit.app.shizuku

import android.content.Context
import androidx.annotation.Keep
import java.io.File
import kotlin.system.exitProcess

/**
 * Shizuku UserService that runs in Shizuku's ADB shell process to read the
 * local kernel neighbor (ARP) cache on Android 10+ where /proc/net/arp is restricted.
 */
@Keep
class ArpReaderUserService : IArpReaderService.Stub {

    @Keep
    constructor() : super()

    @Keep
    constructor(@Suppress("UNUSED_PARAMETER") context: Context) : super()

    override fun destroy() {
        exitProcess(0)
    }

    override fun readNeighborTable(): String {
        val output = StringBuilder()

        runCatching {
            val process = ProcessBuilder("ip", "neigh", "show")
                .redirectErrorStream(true)
                .start()
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            if (text.isNotBlank()) {
                output.appendLine("#IP_NEIGH")
                output.appendLine(text)
            }
        }

        runCatching {
            val arpFile = File("/proc/net/arp")
            if (arpFile.exists() && arpFile.canRead()) {
                output.appendLine("#PROC_ARP")
                output.appendLine(arpFile.readText())
            }
        }

        return output.toString()
    }
}
