package io.github.tamilselvanmsr.networktools.core.remote

import org.json.JSONObject

/** What a remote server speaks. */
enum class RemoteKind(val label: String, val port: Int, val summary: String, val scheme: String, val hasFiles: Boolean) {
    SMB("SMB", 445, "Windows and NAS shares", "smb", true),
    FTP("FTP", 21, "The classic file transfer", "ftp", true),
    SFTP("SFTP", 22, "Files over SSH", "sftp", true),
    WEBDAV("WebDAV", 443, "Files over the web", "https", true),
    SSH("SSH", 22, "Terminal, encrypted", "ssh", false),
    TELNET("Telnet", 23, "Terminal, unencrypted", "telnet", false),
    ;

    /** The port where a protocol with several kinds of protection waits. */
    fun portFor(protection: Protection): Int = when {
        this == FTP && protection == Protection.TLS -> 990
        this == WEBDAV && protection == Protection.NONE -> 80
        else -> port
    }

    val protections: List<Protection>
        get() = when (this) {
            FTP -> listOf(Protection.NONE, Protection.UPGRADE, Protection.TLS)
            WEBDAV -> listOf(Protection.TLS, Protection.NONE)
            else -> emptyList()
        }
}

enum class Protection(val label: String) { NONE("None"), UPGRADE("TLS on request"), TLS("TLS from the start") }

/** A server that somebody has added. */
data class Remote(
    val id: String,
    val kind: RemoteKind,
    val host: String,
    val port: Int = kind.port,
    val name: String = "",
    val user: String = "",
    val password: String = "",
    /** Windows domain, only for SMB. */
    val domain: String = "",
    /** Where to start, "/" for the server's own choice. On SMB the first part is the share. */
    val path: String = "",
    val protection: Protection = kind.protections.firstOrNull() ?: Protection.NONE,
    /** In OpenSSH, PEM or PuTTY form. */
    val privateKey: String = "",
    val passphrase: String = "",
    /** SHA-256 of the key or certificate that somebody has agreed to. */
    val trusted: String = "",
) {
    val title: String get() = name.ifEmpty { host }

    /** Like "sftp://me@nas:2222/media". Never holds the password. */
    val address: String
        get() = buildString {
            append(if (kind == RemoteKind.WEBDAV && protection == Protection.NONE) "http" else if (kind == RemoteKind.FTP && protection == Protection.TLS) "ftps" else if (kind == RemoteKind.FTP && protection == Protection.UPGRADE) "ftpes" else kind.scheme).append("://")
            if (user.isNotEmpty()) append(user).append('@')
            append(if (host.contains(':')) "[$host]" else host)
            if (port != kind.portFor(protection)) append(':').append(port)
            if (path.trim('/').isNotEmpty()) append('/').append(path.trim('/'))
        }

    /** @param hide encrypts what nobody else should read */
    fun toJson(hide: (String) -> String): JSONObject = JSONObject().put("id", id).put("kind", kind.name).put("host", host).put("port", port).put("name", name).put("user", user).put("domain", domain).put("path", path).put("protection", protection.name).put("trusted", trusted).apply {
        for ((key, secret) in listOf("password" to password, "key" to privateKey, "passphrase" to passphrase)) if (secret.isNotEmpty()) put(key, hide(secret))
    }

    companion object {
        /** @param reveal undoes what `hide` did. Null when it cannot, for instance after the phone's keys were reset; then the secret has to be typed again. */
        fun fromJson(json: JSONObject, reveal: (String) -> String?): Remote? {
            val kind = RemoteKind.entries.firstOrNull { it.name == json.optString("kind") } ?: return null
            fun secret(key: String) = json.optString(key).takeIf { it.isNotEmpty() }?.let(reveal).orEmpty()
            return Remote(
                json.optString("id"), kind, json.optString("host"), json.optInt("port", kind.port), json.optString("name"), json.optString("user"), secret("password"), json.optString("domain"), json.optString("path"),
                Protection.entries.firstOrNull { it.name == json.optString("protection") } ?: Protection.NONE, secret("key"), secret("passphrase"), json.optString("trusted"),
            )
        }

        private val address = Regex("""^(?:([A-Za-z][A-Za-z0-9+.-]*)://)?(?:([^@/]*)@)?(\[[^\]]+]|[^/:\\]+)(?::(\d{1,5}))?([/\\].*)?$""")

        /** Reads what people paste: "sftp://me@nas:2222/media", "\\nas\media", "nas:2121", "fe80::1". Passwords in links are taken over. Null when it is no address. */
        fun parse(text: String, kind: RemoteKind, id: String = ""): Remote? {
            var clean = text.trim()
            if (clean.isEmpty() || clean.any { it.isWhitespace() } && !clean.startsWith("\\\\")) return null
            if (clean.startsWith("\\\\")) clean = "smb://" + clean.drop(2).replace('\\', '/')
            // An IPv6 address without brackets has colons of its own.
            if (!clean.contains("://") && clean.count { it == ':' } > 1 && !clean.startsWith("[") && !clean.contains('@')) clean = "[$clean]"
            val match = address.find(clean) ?: return null
            val (scheme, account, host, port, path) = match.destructured
            val (found, protection) = when (scheme.lowercase()) {
                "" -> kind to null
                "smb", "cifs" -> RemoteKind.SMB to null
                "ftp" -> RemoteKind.FTP to Protection.NONE
                "ftpes" -> RemoteKind.FTP to Protection.UPGRADE
                "ftps" -> RemoteKind.FTP to Protection.TLS
                "sftp" -> RemoteKind.SFTP to null
                "ssh" -> RemoteKind.SSH to null
                "telnet" -> RemoteKind.TELNET to null
                "https", "davs", "webdavs" -> RemoteKind.WEBDAV to Protection.TLS
                "http", "dav", "webdav" -> RemoteKind.WEBDAV to Protection.NONE
                else -> return null
            }
            val guard = protection ?: found.protections.firstOrNull() ?: Protection.NONE
            val number = if (port.isEmpty()) found.portFor(guard) else port.toInt().takeIf { it in 1..65535 } ?: return null
            fun plain(part: String) = if (scheme.isEmpty()) part else decodePercent(part)
            return Remote(id, found, host.trim('[', ']').substringBefore('%'), number, user = plain(account.substringBefore(':')), password = plain(account.substringAfter(':', "")), path = plain(path).replace('\\', '/').let { if (it == "/") "" else it }, protection = guard)
        }
    }
}

data class RemoteFile(val name: String, val path: String, val isFolder: Boolean, val size: Long? = null, val modified: Long? = null, /** Rights, owner or the like. */ val note: String = "", /** Leads to somewhere else. What is inside must not be deleted along with it. */ val isLink: Boolean = false) {
    val isHidden: Boolean get() = name.startsWith(".") || name.endsWith("$")
}

/**
 * Files on another machine. All calls block, and only one at a time may be under way, a stream included. Paths are absolute and use "/".
 *
 * Failures come as [java.io.IOException] with a text that people can read.
 */
interface FileSpace : AutoCloseable {
    /** Where the server puts people who log in. */
    val home: String
    val isAlive: Boolean
    fun list(path: String): List<RemoteFile>
    fun read(path: String, offset: Long = 0): java.io.InputStream

    /** Replaces the file. It is complete once the stream has been closed without an error. @param size how much will come, when that is known */
    fun write(path: String, size: Long? = null): java.io.OutputStream
    fun makeFolder(path: String)

    /** Folders have to be empty. Of a link, only the link goes. */
    fun delete(file: RemoteFile)
    fun rename(from: String, to: String)

    /** A second way to the same files, for a transfer that runs beside other work. */
    fun another(): FileSpace
}

/** The server showed a key or certificate that nobody has agreed to yet, or another one than before. */
class UntrustedServer(val host: String, val what: String, val fingerprint: String, val before: String, val reason: String) : java.io.IOException("$host is not trusted yet")

/** The server wants another name or password. */
class LoginRefused(message: String) : java.io.IOException(message)

object Paths {
    fun join(folder: String, name: String): String = if (folder.endsWith("/")) "$folder$name" else "$folder/$name"
    fun parent(path: String): String = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
    fun name(path: String): String = path.trimEnd('/').substringAfterLast('/')

    /** Resolves "." and "..", without ever leaving the root. */
    fun resolve(folder: String, path: String): String {
        val parts = ArrayDeque<String>()
        for (part in (if (path.startsWith("/")) path else "$folder/$path").split('/')) when (part) {
            "", "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts.addLast(part)
        }
        return "/" + parts.joinToString("/")
    }

    /** Whether a name can be used for one file. Keeps a server from pointing a download somewhere else. */
    fun isName(name: String): Boolean = name.isNotEmpty() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it == '\u0000' }
}

fun decodePercent(text: String): String {
    if (!text.contains('%')) return text
    val out = java.io.ByteArrayOutputStream()
    var at = 0
    while (at < text.length) {
        val code = if (text[at] == '%' && at + 2 < text.length) text.substring(at + 1, at + 3).toIntOrNull(16) else null
        if (code != null) {
            out.write(code)
            at += 3
        } else {
            val length = Character.charCount(text.codePointAt(at))
            out.write(text.substring(at, at + length).toByteArray())
            at += length
        }
    }
    return String(out.toByteArray(), Charsets.UTF_8)
}

/** For one part of a path. */
fun encodePercent(text: String): String = text.toByteArray().joinToString("") { byte ->
    val char = (byte.toInt() and 0xFF).toChar()
    if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") "$char" else "%%%02X".format(byte)
}
