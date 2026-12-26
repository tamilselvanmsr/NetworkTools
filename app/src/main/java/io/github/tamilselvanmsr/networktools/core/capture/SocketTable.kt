package io.github.tamilselvanmsr.networktools.core.capture

/** Finds out whose connection it is from the kernel's socket tables (/proc/net/tcp and its siblings), which apps may read up to Android 9. */
object SocketTable {
    /**
     * @param lines a table's lines, its heading included
     * @return the owner's user id, or -1
     */
    fun ownerOf(lines: Sequence<String>, localPort: Int, remote: ByteArray, remotePort: Int): Int {
        var loose = -1
        for (line in lines) {
            val columns = line.trim().split(' ').filter { it.isNotEmpty() }
            if (columns.size < 8 || portOf(columns[1]) != localPort) continue
            val owner = columns[7].toIntOrNull() ?: continue
            // A socket that talks to nobody in particular may be the one, unless another fits exactly.
            if (portOf(columns[2]) == 0) loose = owner else if (portOf(columns[2]) == remotePort && addressOf(columns[2])?.contentEquals(remote) == true) return owner
        }
        return loose
    }

    private fun portOf(end: String): Int = end.substringAfter(':', "").toIntOrNull(16) ?: -1

    /** The kernel prints addresses as 32-bit words in the processor's own order, which is backwards on every phone. */
    private fun addressOf(end: String): ByteArray? {
        val digits = end.substringBefore(':')
        if (digits.length != 8 && digits.length != 32) return null
        val bytes = ByteArray(digits.length / 2) { index -> digits.substring((index xor 3) * 2, (index xor 3) * 2 + 2).toIntOrNull(16)?.toByte() ?: return null }
        // An IPv4 address on an IPv6 socket.
        val isMapped = bytes.size == 16 && (0 until 10).all { bytes[it].toInt() == 0 } && bytes[10].toInt() == -1 && bytes[11].toInt() == -1
        return if (isMapped) bytes.copyOfRange(12, 16) else bytes
    }
}
