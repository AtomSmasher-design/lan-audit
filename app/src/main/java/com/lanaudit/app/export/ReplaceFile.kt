package com.lanaudit.app.export

import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Opens a chosen file so that nothing of an older one can be left behind the new contents.
 *
 * Some storage apps refuse to empty a file first. Plain writing then starts at the top and can leave the end of a longer
 * old file in place, so it is only used when the file is empty. Otherwise nothing is written and the old file is kept.
 */
internal fun openToReplace(
    emptied: () -> OutputStream?,
    hasContents: () -> Boolean,
    plain: () -> OutputStream?
): OutputStream? {
    runCatching(emptied).getOrNull()?.let { return it }
    check(!hasContents()) { "this storage app can't fully replace an existing file. The old file was not changed. Save under a new name instead." }
    return plain()
}

/**
 * Generates export bytes before opening/truncating the destination stream so a failed or cancelled
 * export never truncates an existing file, and defensively truncates seekable [FileOutputStream]
 * channels to the exact written length in case a storage provider ignored `"t"` on `"wt"`.
 */
internal suspend fun replaceFileBytes(
    generate: suspend () -> ByteArray,
    openOutput: () -> OutputStream?
) {
    val payload = generate()
    val stream = openOutput() ?: error("Unable to open chosen export location.")
    stream.use { out ->
        out.write(payload)
        out.flush()
        if (out is FileOutputStream) {
            runCatching { out.channel.truncate(payload.size.toLong()) }
        }
    }
}
