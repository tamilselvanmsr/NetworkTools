package io.github.tamilselvanmsr.networktools.core.remote

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.session.SMB2GuestSigningRequiredException
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.PipeShare
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Shared folders of Windows, Samba and NAS boxes. The first part of a path is the share. */
class SmbFiles(remote: Remote, timeoutMs: Int = 20_000) : FileSpace {
    private val client = SMBClient(
        SmbConfig.builder().withTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS).withSoTimeout(0L, TimeUnit.MILLISECONDS).withDfsEnabled(false).withMultiProtocolNegotiate(true).withSigningRequired(false).withEncryptData(false)
            .withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0, SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2).build(),
    )
    private val session: Session
    private val shares = ConcurrentHashMap<String, DiskShare>()
    override val home: String = "/" + remote.path.trim('/')
    override val isAlive get() = session.connection.isConnected

    /** Like "SMB 3.1.1". */
    val software: String

    init {
        try {
            val connection = client.connect(remote.host, remote.port)
            software = connection.negotiatedProtocol.dialect.name.replaceFirst('_', ' ').replace('_', '.')
            session = act {
                connection.authenticate(if (remote.user.isEmpty()) AuthenticationContext.guest() else AuthenticationContext(remote.user.substringAfter('\\'), remote.password.toCharArray(), remote.domain.ifEmpty { remote.user.substringBefore('\\', "") }.ifEmpty { null }))
            }
        } catch (error: Exception) {
            client.close()
            throw if (error is SMBRuntimeException) IOException(error.message, error) else error
        }
    }

    private fun <T> act(block: () -> T): T = try {
        block()
    } catch (error: SMBApiException) {
        throw when (error.status) {
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED, NtStatus.STATUS_ACCOUNT_DISABLED, NtStatus.STATUS_PASSWORD_EXPIRED -> LoginRefused("The server refused the name or the password")
            NtStatus.STATUS_ACCESS_DENIED -> IOException("The server does not allow that")
            NtStatus.STATUS_BAD_NETWORK_NAME -> IOException("There is no shared folder with this name")
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE -> java.io.FileNotFoundException("There is nothing with this name")
            NtStatus.STATUS_OBJECT_NAME_COLLISION -> IOException("There is something with this name already")
            NtStatus.STATUS_DIRECTORY_NOT_EMPTY -> IOException("The folder is not empty")
            NtStatus.STATUS_SHARING_VIOLATION -> IOException("Another program is using the file")
            else -> IOException("The server answered ${error.status}", error)
        }
    } catch (_: SMB2GuestSigningRequiredException) {
        // Windows takes people whom it does not know for guests, and then refuses to talk to them.
        throw LoginRefused("The server does not know this name, or the password is wrong")
    } catch (error: SMBRuntimeException) {
        val causes = generateSequence<Throwable>(error) { it.cause }.take(10).toList()
        throw if (causes.any { it is java.util.concurrent.TimeoutException }) java.net.SocketTimeoutException("No answer in time") else causes.firstNotNullOfOrNull { cause -> (cause as? IOException)?.takeIf { it !is TransportException } } ?: IOException("The connection broke off", error)
    }

    /** The share and what is below it, in the server's spelling. */
    private fun locate(path: String): Pair<DiskShare, String> {
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) throw IOException("Only shared folders can be here")
        val name = parts.first()
        val share = shares[name]?.takeIf { it.isConnected } ?: act { session.connectShare(name) }.let { it as? DiskShare ?: throw IOException("$name holds no files") }.also { shares[name] = it }
        return share to parts.drop(1).joinToString("\\")
    }

    override fun list(path: String): List<RemoteFile> {
        if (path.trim('/').isEmpty()) return shareList()
        val (share, below) = locate(path)
        return act { share.list(below) }.filter { Paths.isName(it.fileName) }.map { entry ->
            val isFolder = entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
            val marks = listOf(FileAttributes.FILE_ATTRIBUTE_HIDDEN to "hidden", FileAttributes.FILE_ATTRIBUTE_READONLY to "read-only", FileAttributes.FILE_ATTRIBUTE_SYSTEM to "system").filter { entry.fileAttributes and it.first.value != 0L }
            RemoteFile(entry.fileName, Paths.join(path, entry.fileName), isFolder, if (isFolder) null else entry.endOfFile, entry.lastWriteTime.toEpochMillis(), marks.joinToString { it.second }, entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L && isFolder)
        }
    }

    /** Asks for the names of the shares, the way that Windows itself does. */
    private fun shareList(): List<RemoteFile> {
        val names = try {
            act { session.connectShare("IPC$") }.use { share ->
                val pipe = act { (share as PipeShare).open("srvsvc", SMB2ImpersonationLevel.Impersonation, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null) }
                pipe.use {
                    act { it.transact(ShareList.bind()) }.let(ShareList::checkBound)
                    var answer = act { it.transact(ShareList.request(session.connection.remoteHostname)) }
                    // A long list comes in several pieces.
                    while (!ShareList.isLast(answer)) {
                        val more = ByteArray(64 * 1024)
                        val count = act { it.read(more) }
                        if (count <= 0) break
                        answer = ShareList.joined(answer, more.copyOf(count))
                    }
                    ShareList.parse(answer)
                }
            }
        } catch (error: IOException) {
            throw SharesHidden(error)
        }
        return names.filter { it.isFolder }.map { RemoteFile(it.name, "/${it.name}", true, note = it.remark) }
    }

    override fun read(path: String, offset: Long): InputStream {
        val (share, below) = locate(path)
        val file = act { share.openFile(below, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null) }
        return object : InputStream() {
            private var at = offset
            private val block = ByteArray(BLOCK)
            private var start = 0
            private var end = 0
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
            override fun read(target: ByteArray, first: Int, length: Int): Int {
                if (length == 0) return 0
                if (start == end) {
                    val count = act { file.read(block, at) }
                    if (count <= 0) return -1
                    at += count
                    start = 0
                    end = count
                }
                val count = minOf(length, end - start)
                block.copyInto(target, first, start, start + count)
                start += count
                return count
            }

            override fun close() = file.closeSilently()
        }
    }

    override fun write(path: String, size: Long?): OutputStream {
        val (share, below) = locate(path)
        val file = act { share.openFile(below, EnumSet.of(AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null) }
        return object : OutputStream() {
            private var at = 0L
            private val block = ByteArray(BLOCK)
            private var filled = 0
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
            override fun write(source: ByteArray, start: Int, length: Int) {
                var done = 0
                while (done < length) {
                    val count = minOf(length - done, block.size - filled)
                    source.copyInto(block, filled, start + done, start + done + count)
                    filled += count
                    done += count
                    if (filled == block.size) flush()
                }
            }

            override fun flush() {
                var sent = 0
                while (sent < filled) {
                    val from = sent
                    val count = act { file.write(block, at, from, filled - from) }.toInt()
                    if (count <= 0) throw IOException("The server takes no more")
                    sent += count
                    at += count
                }
                filled = 0
            }

            override fun close() {
                try {
                    flush()
                } finally {
                    act { file.close() }
                }
            }
        }
    }

    override fun makeFolder(path: String) = locate(path).let { (share, below) -> act { share.mkdir(below) } }
    override fun delete(file: RemoteFile) = locate(file.path).let { (share, below) ->
        if (below.isEmpty()) throw IOException("Shared folders cannot be deleted from here")
        act { if (file.isFolder) share.rmdir(below, false) else share.rm(below) }
    }

    override fun rename(from: String, to: String) {
        val (share, below) = locate(from)
        val (other, target) = locate(to)
        if (share !== other || below.isEmpty()) throw IOException("That works only within one shared folder")
        act { share.open(below, EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, EnumSet.noneOf(SMB2CreateOptions::class.java)).use { it.rename(target) } }
    }

    override fun another(): FileSpace = this.let { original ->
        object : FileSpace by original {
            override fun close() = Unit
        }
    }

    override fun close() {
        runCatching { session.close() }
        runCatching { client.close() }
    }

    private companion object {
        const val BLOCK = 1024 * 1024
    }
}

/** The server keeps the names of its shared folders to itself. Whoever knows one can still open it. */
class SharesHidden(cause: Throwable) : IOException("This server does not say which folders it shares.", cause)

/** NetShareEnumAll of MS-SRVS over DCE/RPC, just enough to learn the names of the shares. */
object ShareList {
    data class Share(val name: String, val type: Int, val remark: String) {
        /** The other kinds are printers, devices and the pipe for calls like this one. */
        val isFolder: Boolean get() = type and 0xFFFF == 0
    }

    private fun buffer(size: Int = 1024): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteBuffer.finished(): ByteArray = apply { putShort(8, position().toShort()) }.let { it.array().copyOf(it.position()) }

    /** The head that all messages share: version 5.0, the kind, first and last piece, little endian. The length follows at the end. */
    private fun ByteBuffer.head(kind: Int, call: Int): ByteBuffer = put(5).put(0).put(kind.toByte()).put(3).put(0x10).put(0).put(0).put(0).putShort(0).putShort(0).putInt(call)

    private fun ByteBuffer.id(text: String, version: Int): ByteBuffer {
        val parts = text.split('-')
        putInt(parts[0].toLong(16).toInt()).putShort(parts[1].toInt(16).toShort()).putShort(parts[2].toInt(16).toShort())
        (parts[3] + parts[4]).chunked(2).forEach { put(it.toInt(16).toByte()) }
        return putInt(version)
    }

    /** Asks for the server service, written in the usual encoding. */
    fun bind(): ByteArray = buffer().head(11, 1).putShort(PIECE).putShort(PIECE).putInt(0).put(1).put(0).putShort(0).putShort(0).put(1).put(0)
        .id("4b324fc8-1670-01d3-1278-5a47bf6ee188", 3).id("8a885d04-1ceb-11c9-9fe8-08002b104860", 2).finished()

    fun checkBound(answer: ByteArray) {
        if (answer.size < 16 || answer[2].toInt() != 12) throw IOException("no list")
    }

    /** Call number 15, with the level of detail 1: names, kinds and remarks. */
    fun request(server: String): ByteArray {
        val name = "\\\\$server\u0000"
        // Kind 0 is a request. Windows never answers any other kind.
        val out = buffer(1024 + name.length * 2).head(0, 2).putInt(0).putShort(0).putShort(15)
        out.putInt(0x20000).putInt(name.length).putInt(0).putInt(name.length)
        name.forEach { out.putShort(it.code.toShort()) }
        while (out.position() % 4 != 0) out.put(0)
        // Level, the same again as the choice, a list that is still empty, no limit, start at the beginning.
        out.putInt(1).putInt(1).putInt(0x20004).putInt(0).putInt(0).putInt(-1).putInt(0)
        return out.finished()
    }

    private fun lengthAt(bytes: ByteArray, start: Int) = (bytes[start + 8].toInt() and 0xFF) or (bytes[start + 9].toInt() and 0xFF shl 8)

    /** Where the pieces of an answer begin. */
    private fun pieces(bytes: ByteArray): List<Int> = generateSequence(0) { start -> (start + lengthAt(bytes, start)).takeIf { it > start && it + 24 <= bytes.size } }.toList()

    fun isLast(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return true
        val last = pieces(bytes).last()
        return bytes[last + 3].toInt() and 2 != 0 && last + lengthAt(bytes, last) <= bytes.size
    }

    fun joined(one: ByteArray, two: ByteArray): ByteArray = one + two

    fun parse(answer: ByteArray): List<Share> {
        if (answer.size < 24 || answer[2].toInt() != 2) throw IOException("no list")
        val content = pieces(answer).fold(ByteArray(0)) { all, start -> all + answer.copyOfRange(start + 24, minOf(start + lengthAt(answer, start), answer.size)) }
        val input = ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN)
        try {
            input.position(12)
            val count = input.getInt()
            // Where the result code says "access denied", there is no list.
            if (count == 0 || input.getInt() == 0) return if (content.size >= 4 && input.getInt(content.size - 4) == 5) throw IOException("access denied") else emptyList()
            input.getInt()
            if (count !in 1..10_000) throw IOException("no list")
            val entries = List(count) { Triple(input.getInt(), input.getInt(), input.getInt()) }
            fun text(reference: Int): String {
                if (reference == 0) return ""
                input.getInt()
                input.getInt()
                val length = input.getInt()
                if (length !in 0..4096) throw IOException("no list")
                val chars = CharArray(length) { input.getShort().toInt().toChar() }
                while (input.position() % 4 != 0 && input.hasRemaining()) input.get()
                return String(chars).trimEnd('\u0000')
            }
            return entries.map { (name, type, remark) -> Share(text(name), type, text(remark)) }
        } catch (_: java.nio.BufferUnderflowException) {
            throw IOException("no list")
        } catch (_: IllegalArgumentException) {
            throw IOException("no list")
        }
    }

    private const val PIECE: Short = 4280
}
