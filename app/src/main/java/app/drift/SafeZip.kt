package app.drift

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Reads zips that anyone could have made (skins, backups) without trusting them (#24):
 * sizes are counted while unpacking (a zip's own size fields can lie), entries and totals are
 * capped, odd or duplicate names are refused, and nothing is ever written to disk under a name
 * taken from the zip. Everything comes back in memory, keyed by name.
 */
object SafeZip {
    class Limits(
        /** Bytes read from the file itself (compressed). */
        val maxInput: Long,
        val maxEntries: Int,
        val maxEntry: Long,
        /** All entries together, unpacked. */
        val maxTotal: Long,
    )

    /** Too big, too many, or a name we won't accept. [message] is friendly. */
    class Refused(message: String) : IOException(message)

    /**
     * Unpacks [input] within [limits]. Entries [accept] says no to are skipped without being kept.
     * Directories are ignored.
     */
    fun read(input: InputStream, limits: Limits, accept: (String) -> Boolean = { true }): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        val seen = HashSet<String>()
        var total = 0L
        var count = 0
        ZipInputStream(Capped(input, limits.maxInput)).use { z ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val e = z.nextEntry ?: break
                if (++count > limits.maxEntries) throw Refused("That file has too many parts")
                val name = e.name
                if (!safeName(name)) throw Refused("That file has a part with an odd name")
                if (!seen.add(name)) throw Refused("That file has two parts with the same name")
                if (e.isDirectory) continue
                val keep = accept(name)
                val b = if (keep) ByteArrayOutputStream() else null
                var size = 0L
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    size += n
                    total += n
                    if (size > limits.maxEntry || total > limits.maxTotal) throw Refused("That file is too big")
                    b?.write(buf, 0, n)
                }
                if (b != null) out[name] = b.toByteArray()
            }
        }
        return out
    }

    /** Plain relative names only: no "..", no leading slash, no backslashes or control characters. */
    fun safeName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 200 && !name.startsWith("/") && !name.contains('\\') &&
            name.split('/').none { it == ".." || it == "." } && name.none { it.isISOControl() }

    fun write(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    /** Reads at most [max] bytes from [input], then refuses. */
    fun readCapped(input: InputStream, max: Long): ByteArray {
        val b = ByteArrayOutputStream()
        Capped(input, max).use { it.copyTo(b) }
        return b.toByteArray()
    }

    private class Capped(input: InputStream, private val max: Long) : FilterInputStream(input) {
        private var read = 0L
        private fun count(n: Int): Int {
            if (n > 0) {
                read += n
                if (read > max) throw Refused("That file is too big")
            }
            return n
        }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
        override fun skip(n: Long): Long = super.skip(n).also { count(it.toInt()) }
    }
}
