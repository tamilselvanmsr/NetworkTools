package io.github.tamilselvanmsr.networktools.platform

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.net.toUri
import io.github.tamilselvanmsr.networktools.BuildConfig
import io.github.tamilselvanmsr.networktools.core.net.closeQuietly
import io.github.tamilselvanmsr.networktools.core.remote.DiskFiles
import io.github.tamilselvanmsr.networktools.core.remote.FtpServer
import io.github.tamilselvanmsr.networktools.core.remote.ServerEvent
import io.github.tamilselvanmsr.networktools.core.remote.SharedFiles
import java.io.IOException
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ServerSettings(
    val port: Int, val user: String, val password: String, val canWrite: Boolean, val encrypts: Boolean,
    /** A folder from Android's file chooser, [PhoneServer.EVERYTHING], or empty for none yet. */
    val folder: String,
)

data class ServerState(val isOn: Boolean = false, val error: String = "", /** SHA-256 of the certificate, when the server encrypts. */ val fingerprint: String = "")

/** This phone's own FTP server. */
class PhoneServer(private val context: Context, private val store: Store) {
    private val vault = Vault("ftp-server")
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var server: FtpServer? = null
    private val current = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = current
    private val log = MutableStateFlow<List<ServerEvent>>(emptyList())

    /** The latest first. */
    val events: StateFlow<List<ServerEvent>> = log
    val clients: Int get() = server?.clientCount ?: 0
    val sent: Long get() = server?.sent?.get() ?: 0
    val received: Long get() = server?.received?.get() ?: 0

    /** Whether the whole storage can be offered. Google Play allows that only to file managers. */
    val canOfferEverything: Boolean get() = Build.VERSION.SDK_INT >= 30 && BuildConfig.FLAVOR == "full"
    val mayUseEverything: Boolean get() = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    fun settings() = ServerSettings(
        store.text("ftp.port").toIntOrNull() ?: 2121, store.text("ftp.user", "phone"), store.text("ftp.password").let { if (it.isEmpty()) null else vault.reveal(it) } ?: newPassword().also { store.setText("ftp.password", vault.hide(it)) },
        store.flag("ftp.write", false), store.flag("ftp.tls", false), store.text("ftp.folder"),
    )

    fun save(settings: ServerSettings) {
        store.setText("ftp.port", "${settings.port}")
        store.setText("ftp.user", settings.user)
        store.setText("ftp.password", vault.hide(settings.password))
        store.setFlag("ftp.write", settings.canWrite)
        store.setFlag("ftp.tls", settings.encrypts)
        store.setText("ftp.folder", settings.folder)
    }

    /** Easy to read and to type. */
    fun newPassword(): String = SecureRandom().let { random -> (1..10).map { "abcdefghjkmnpqrstuvwxyz23456789"[random.nextInt(31)] }.joinToString("") }

    /** Keeps the right to use a picked folder after a restart. */
    fun adopt(folder: Uri): String {
        val rights = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(folder, rights) }.onFailure { context.contentResolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        return folder.toString()
    }

    fun nameOf(folder: String): String = when (folder) {
        "" -> ""
        EVERYTHING -> "The whole storage"
        else -> runCatching { android.provider.DocumentsContract.getTreeDocumentId(folder.toUri()) }.getOrDefault("").let { id -> id.substringAfter(':').ifEmpty { if (id.startsWith("primary")) "The phone's storage" else "Memory card" } }
    }

    /** Blocks for a moment. */
    @Synchronized
    fun start(settings: ServerSettings) {
        stop()
        try {
            val files: SharedFiles = when (settings.folder) {
                "" -> throw IOException("Pick a folder first.")
                EVERYTHING -> if (mayUseEverything) DiskFiles(Environment.getExternalStorageDirectory()) else throw IOException("Android has not given access to the whole storage.")
                else -> PickedFiles(context, settings.folder.toUri())
            }
            files.list("/")
            val certificate = if (settings.encrypts) certificate() else null
            val next = FtpServer(files, settings.port, settings.user, settings.password, settings.canWrite, certificate?.first, isWelcome = ::isWelcome) { event -> log.update { (listOf(event) + it).take(200) } }
            try {
                next.start()
            } catch (error: IOException) {
                next.closeQuietly()
                throw IOException("Port ${settings.port} is in use or not allowed. Choose another one above 1024.", error)
            }
            server = next
            current.value = ServerState(isOn = true, fingerprint = certificate?.second.orEmpty())
        } catch (error: Exception) {
            current.value = ServerState(error = error.message ?: "The server could not be started.")
        }
    }

    @Synchronized
    fun stop() {
        server?.closeQuietly()
        server = null
        current.value = ServerState()
    }

    /** The addresses that belong to mobile data. */
    @Suppress("DEPRECATION")
    private fun mobileAddresses(): Set<InetAddress> = connectivity?.allNetworks.orEmpty().filter { connectivity?.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true }
        .flatMap { connectivity?.getLinkProperties(it)?.linkAddresses.orEmpty() }.map { it.address }.toSet()

    /** Nobody gets in over the mobile network, where the phone may have an address that the whole world can reach. */
    private fun isWelcome(own: InetAddress): Boolean = own.isLoopbackAddress || own !in mobileAddresses()

    /** Where computers can reach the server. One IPv6 address is enough, phones have several of them. */
    fun addresses(): List<String> {
        val mobile = mobileAddresses()
        val all = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty().filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }.flatMap { it.inetAddresses.toList() }.filter { it !in mobile && !it.isLinkLocalAddress }
        val (short, long) = all.partition { it is Inet4Address }
        return (short + long.take(1)).map { it.hostAddress.orEmpty().substringBefore('%') }
    }

    /** A certificate of the phone's own. Nobody vouches for it, so people compare its fingerprint once. */
    private fun certificate(): Pair<SSLContext, String> {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(KEY)) {
            val end = Calendar.getInstance().apply { add(Calendar.YEAR, 20) }.time
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
                initialize(
                    KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY).setKeySize(256).setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                        .setCertificateSubject(X500Principal("CN=Network Tools FTP server")).setCertificateSerialNumber(BigInteger(64, SecureRandom())).setCertificateNotBefore(Date(System.currentTimeMillis() - 86_400_000)).setCertificateNotAfter(end).build(),
                )
                generateKeyPair()
            }
        }
        val own = store.getCertificate(KEY) as X509Certificate
        val shown = MessageDigest.getInstance("SHA-256").digest(own.encoded).joinToString(":") { "%02X".format(it) }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(OwnKey(store.getKey(KEY, null) as PrivateKey, own)), null, null) } to shown
    }

    /** Presents this one certificate. Android's store also holds the keys for passwords, which are no use here. */
    private class OwnKey(private val key: PrivateKey, private val certificate: X509Certificate) : X509ExtendedKeyManager() {
        private fun choose(kind: String?) = if (kind.orEmpty().startsWith("EC")) KEY else null
        override fun getServerAliases(kind: String?, issuers: Array<out Principal>?): Array<String> = listOfNotNull(choose(kind)).toTypedArray()
        override fun chooseServerAlias(kind: String?, issuers: Array<out Principal>?, socket: Socket?): String? = choose(kind)
        override fun chooseEngineServerAlias(kind: String?, issuers: Array<out Principal>?, engine: SSLEngine?): String? = choose(kind)
        override fun getClientAliases(kind: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseClientAlias(kinds: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(certificate)
        override fun getPrivateKey(alias: String?): PrivateKey = key
    }

    companion object {
        const val EVERYTHING = "everything"
        private const val KEY = "ftp-server-certificate"
    }
}
