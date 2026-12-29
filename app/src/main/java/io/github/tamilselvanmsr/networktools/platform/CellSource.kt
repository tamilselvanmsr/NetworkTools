package io.github.tamilselvanmsr.networktools.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.SystemClock
import android.telephony.AccessNetworkConstants
import android.telephony.BarringInfo
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoTdscdma
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.ClosedSubscriberGroupInfo
import android.telephony.NetworkRegistrationInfo
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.core.attempt
import io.github.tamilselvanmsr.networktools.core.cell.CellRole
import io.github.tamilselvanmsr.networktools.core.cell.FactGroup
import io.github.tamilselvanmsr.networktools.core.cell.MobileCountries
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Tower
import io.github.tamilselvanmsr.networktools.core.cell.TowerFacts
import kotlin.coroutines.resume
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class SimStatus(
    val slot: Int,
    val carrier: String,
    val network: String,
    val mccMnc: String,
    val country: String,
    val technology: String,
    val roaming: Boolean,
    val simOperator: String,
    /** Bandwidth of every carrier in use, in kHz. More than one means carrier aggregation. */
    val bandwidths: List<Int>,
    /** Everything else that Android tells about the connection of this SIM. */
    val details: List<FactGroup> = emptyList(),
    /** The same in Android's own words, by what it describes. */
    val raw: List<Pair<String, String>> = emptyList(),
)

/** What has gone over mobile data since the phone was started. */
data class MobileCount(val receivedPackets: Long, val sentPackets: Long, val receivedBytes: Long, val sentBytes: Long, val at: Long)

data class CellSnapshot(val sims: List<SimStatus>, val towers: List<Tower>, val hasTelephony: Boolean = true, val count: MobileCount? = null)

class CellSource(private val context: Context) {
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val subscriptions = context.getSystemService(SubscriptionManager::class.java)

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Polls every SIM's modem for the cells it hears. Aggressive mode polls about as fast as modems refresh. */
    @SuppressLint("MissingPermission")
    fun watch(aggressive: Boolean): Flow<CellSnapshot> = callbackFlow {
        if (telephony == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            trySend(CellSnapshot(emptyList(), emptyList(), hasTelephony = false))
            awaitClose()
            return@callbackFlow
        }
        val managers = managers()
        val overrides = java.util.concurrent.ConcurrentHashMap<Int, Int>()
        val barring = java.util.concurrent.ConcurrentHashMap<Int, BarringInfo>()
        val callbacks = if (Build.VERSION.SDK_INT >= 31 && granted(Manifest.permission.READ_PHONE_STATE)) {
            managers.map { (slot, manager) ->
                val callback = DisplayListener { overrides[slot] = it }
                runCatching { manager.registerTelephonyCallback(context.mainExecutor, callback) }
                manager to callback
            } + managers.map { (slot, manager) ->
                val callback = BarringListener { barring[slot] = it }
                runCatching { manager.registerTelephonyCallback(context.mainExecutor, callback) }
                manager to callback
            }
        } else {
            emptyList()
        }
        launch {
            val remembered = LinkedHashMap<String, Pair<Tower, Long>>()
            while (true) {
                val began = SystemClock.elapsedRealtime()
                // Each SIM has a modem of its own to wait for.
                val heard = coroutineScope { managers.map { (slot, manager) -> async { slot to cells(manager) } }.awaitAll() }
                val now = System.currentTimeMillis()
                val sims = managers.mapNotNull { (slot, manager) -> attempt { status(slot, manager, overrides[slot], barring[slot].takeIf { Build.VERSION.SDK_INT >= 31 }) } }
                for ((slot, found) in heard) {
                    remembered.replaceAll { _, value -> value.copy(first = value.first.copy(serving = value.first.serving && value.first.sim != slot)) }
                    for (info in found) attempt { convert(info, slot) }?.let { remembered[it.key] = it to now }
                }
                // Neighbours come and go between readings, so keep them on screen for a while.
                remembered.values.removeAll { now - it.second > if (aggressive) 60_000 else 15_000 }
                val towers = remembered.values.map { (tower, at) -> tower.copy(ageMs = now - at) }
                trySend(CellSnapshot(sims, towers.sortedWith(compareByDescending<Tower> { it.serving }.thenByDescending { it.cellId != null }.thenByDescending { it.dbm ?: -999 }), count = count()))
                // The time that the modem has taken counts, so that aggressive mode keeps its two seconds.
                delay(if (aggressive) (2_000 - (SystemClock.elapsedRealtime() - began)).coerceAtLeast(200) else 6_000)
            }
        }
        awaitClose {
            if (Build.VERSION.SDK_INT >= 31) callbacks.forEach { (manager, callback) -> runCatching { manager.unregisterTelephonyCallback(callback) } }
        }
    }.conflate()

    @RequiresApi(31)
    private class DisplayListener(private val onOverride: (Int) -> Unit) : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
        override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) = onOverride(telephonyDisplayInfo.overrideNetworkType)
    }

    /** Tells which services a cell keeps phones from, as it may do when it is overloaded or broken. */
    @RequiresApi(31)
    private class BarringListener(private val onInfo: (BarringInfo) -> Unit) : TelephonyCallback(), TelephonyCallback.BarringInfoListener {
        override fun onBarringInfoChanged(barringInfo: BarringInfo) = onInfo(barringInfo)
    }

    private fun count(): MobileCount? {
        val received = TrafficStats.getMobileRxPackets()
        return if (received < 0) null else MobileCount(received, TrafficStats.getMobileTxPackets(), TrafficStats.getMobileRxBytes(), TrafficStats.getMobileTxBytes(), System.currentTimeMillis())
    }

    @SuppressLint("MissingPermission")
    private fun managers(): List<Pair<Int, TelephonyManager>> {
        val active = if (granted(Manifest.permission.READ_PHONE_STATE)) runCatching { subscriptions?.activeSubscriptionInfoList }.getOrNull().orEmpty() else emptyList()
        return active.map { it.simSlotIndex + 1 to telephony.createForSubscriptionId(it.subscriptionId) }.ifEmpty { listOf(1 to telephony) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun cells(manager: TelephonyManager): List<CellInfo> {
        if (Build.VERSION.SDK_INT >= 29) {
            val fresh = withTimeoutOrNull(4000) {
                suspendCancellableCoroutine { continuation ->
                    val callback = object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                            if (continuation.isActive) continuation.resume(cellInfo.toList())
                        }

                        override fun onError(errorCode: Int, detail: Throwable?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                    runCatching { manager.requestCellInfoUpdate(context.mainExecutor, callback) }.onFailure { if (continuation.isActive) continuation.resume(null) }
                }
            }
            if (!fresh.isNullOrEmpty()) return fresh
        }
        return runCatching { manager.allCellInfo }.getOrNull().orEmpty()
    }

    @SuppressLint("MissingPermission")
    private fun status(slot: Int, manager: TelephonyManager, override: Int?, barring: BarringInfo?): SimStatus {
        val code = manager.networkOperator.orEmpty()
        val type = if (granted(Manifest.permission.READ_PHONE_STATE)) runCatching { manager.dataNetworkType }.getOrDefault(0) else 0
        val bandwidths = if (Build.VERSION.SDK_INT >= 28) runCatching { manager.serviceState?.cellBandwidths?.toList() }.getOrNull().orEmpty() else emptyList()
        return SimStatus(
            slot, manager.simOperatorName.orEmpty(), manager.networkOperatorName.orEmpty(), code, MobileCountries.nameOf(code.take(3)), technology(type, override), manager.isNetworkRoaming,
            manager.simOperator.orEmpty(), bandwidths.filter { it in 1..<Int.MAX_VALUE }, details(manager, override, barring), raw(manager, barring),
        )
    }

    @SuppressLint("MissingPermission")
    private fun raw(manager: TelephonyManager, barring: BarringInfo?): List<Pair<String, String>> = listOfNotNull(
        runCatching { manager.serviceState }.getOrNull()?.let { "Service state" to "$it" },
        if (Build.VERSION.SDK_INT >= 28) manager.signalStrength?.let { "Signal strength" to "$it" } else null,
        barring?.let { "Access restrictions" to "$it" },
    )

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun details(manager: TelephonyManager, override: Int?, barring: BarringInfo?): List<FactGroup> {
        fun <T> ask(what: () -> T?): T? = runCatching(what).getOrNull()
        fun yes(value: Boolean?) = value?.let { if (it) "Yes" else "No" }
        fun group(title: String, vararg facts: Pair<String, String?>) = FactGroup(title, facts.mapNotNull { (label, value) -> value?.takeIf { it.isNotBlank() }?.let { label to it } })
        val state = ask { manager.serviceState }
        val service = group(
            "Service",
            "State" to when (state?.state) {
                ServiceState.STATE_IN_SERVICE -> "In service"
                ServiceState.STATE_OUT_OF_SERVICE -> "No service"
                ServiceState.STATE_EMERGENCY_ONLY -> "Emergency calls only"
                ServiceState.STATE_POWER_OFF -> "Radio switched off"
                else -> null
            },
            "Data over" to ask { technology(manager.dataNetworkType, null) }, "Shown in the status bar as" to override?.let { technology(0, it) }, "Calls over" to ask { technology(manager.voiceNetworkType, null) },
            "Network chosen" to state?.let { if (it.isManualSelection) "By hand" else "Automatically" }, "Roaming" to yes(ask { manager.isNetworkRoaming }),
            "Duplex" to if (Build.VERSION.SDK_INT < 28) null else when (state?.duplexMode) {
                ServiceState.DUPLEX_MODE_FDD -> "FDD"
                ServiceState.DUPLEX_MODE_TDD -> "TDD"
                else -> null
            },
            "Channel number" to if (Build.VERSION.SDK_INT >= 28) state?.channelNumber?.takeIf { it > 0 }?.toString() else null,
            "Carriers in use" to if (Build.VERSION.SDK_INT >= 28) state?.cellBandwidths?.filter { it in 1..<Int.MAX_VALUE }?.takeIf { it.isNotEmpty() }?.let { all -> all.joinToString(" + ") { "${it / 1000.0}" } + " MHz" } else null,
        ).let { group -> group.copy(facts = group.facts + state?.let { TowerFacts.hidden("$it") }.orEmpty()) }
        val registrations = if (Build.VERSION.SDK_INT >= 30) state?.networkRegistrationInfoList.orEmpty().map { info ->
            val domain = when (info.domain) {
                NetworkRegistrationInfo.DOMAIN_CS -> "Calls"
                NetworkRegistrationInfo.DOMAIN_PS -> "Data"
                else -> "Calls and data"
            }
            val over = if (info.transportType == AccessNetworkConstants.TRANSPORT_TYPE_WLAN) "Wi-Fi" else "mobile network"
            val services = info.availableServices.mapNotNull {
                when (it) {
                    NetworkRegistrationInfo.SERVICE_TYPE_VOICE -> "calls"
                    NetworkRegistrationInfo.SERVICE_TYPE_DATA -> "data"
                    NetworkRegistrationInfo.SERVICE_TYPE_SMS -> "SMS"
                    NetworkRegistrationInfo.SERVICE_TYPE_VIDEO -> "video calls"
                    NetworkRegistrationInfo.SERVICE_TYPE_EMERGENCY -> "emergency calls"
                    else -> null
                }
            }
            val registered = if (Build.VERSION.SDK_INT >= 34) info.isNetworkRegistered else @Suppress("DEPRECATION") info.isRegistered
            "$domain over $over" to listOf(if (registered) "Registered" else "Not registered", technology(info.accessNetworkTechnology, null), info.registeredPlmn.orEmpty(), services.joinToString()).filter { it.isNotEmpty() }.joinToString(" · ")
        } else emptyList()
        val data = group(
            "Mobile data",
            "Switched on" to yes(ask { manager.isDataEnabled }),
            "Connection" to when (ask { manager.dataState }) {
                TelephonyManager.DATA_CONNECTED -> "Connected"
                TelephonyManager.DATA_CONNECTING -> "Connecting"
                TelephonyManager.DATA_SUSPENDED -> "Paused, for instance by a call"
                TelephonyManager.DATA_DISCONNECTED -> "Not connected"
                else -> null
            },
            "Radio" to when (ask { manager.dataActivity }) {
                TelephonyManager.DATA_ACTIVITY_IN -> "Receiving"
                TelephonyManager.DATA_ACTIVITY_OUT -> "Sending"
                TelephonyManager.DATA_ACTIVITY_INOUT -> "Receiving and sending"
                TelephonyManager.DATA_ACTIVITY_DORMANT -> "Asleep to save power"
                TelephonyManager.DATA_ACTIVITY_NONE -> "Idle"
                else -> null
            },
            "Data while roaming" to yes(if (Build.VERSION.SDK_INT >= 29) ask { manager.isDataRoamingEnabled } else null),
            "Calls and data at once" to yes(ask { manager.isConcurrentVoiceAndDataSupported }),
        ).let { it.copy(facts = it.facts + link()) }
        val sim = group(
            "SIM",
            "Provider" to manager.simOperatorName, "Provider code" to manager.simOperator?.let { if (it.length > 3) "${it.take(3)}-${it.drop(3)}" else it }, "Country" to manager.simCountryIso?.uppercase(),
            "Carrier" to if (Build.VERSION.SDK_INT >= 28) manager.simCarrierIdName?.toString() else null, "Carrier number" to if (Build.VERSION.SDK_INT >= 28) manager.simCarrierId.takeIf { it > 0 }?.toString() else null,
            "SIMs at the same time" to if (Build.VERSION.SDK_INT >= 30) "${manager.activeModemCount} of ${manager.supportedModemCount}" else null,
        )
        val access = if (Build.VERSION.SDK_INT < 31 || barring == null) null else FactGroup(
            "Access to this cell",
            listOf(
                "Data" to BarringInfo.BARRING_SERVICE_TYPE_PS_SERVICE, "Calls" to BarringInfo.BARRING_SERVICE_TYPE_MMTEL_VOICE, "Video calls" to BarringInfo.BARRING_SERVICE_TYPE_MMTEL_VIDEO, "SMS" to BarringInfo.BARRING_SERVICE_TYPE_SMS,
                "Phone's own requests" to BarringInfo.BARRING_SERVICE_TYPE_MO_DATA, "Emergency calls" to BarringInfo.BARRING_SERVICE_TYPE_EMERGENCY,
            ).mapNotNull { (label, type) ->
                val item = barring.getBarringServiceInfo(type)
                when (item.barringType) {
                    BarringInfo.BarringServiceInfo.BARRING_TYPE_NONE -> label to "Open"
                    BarringInfo.BarringServiceInfo.BARRING_TYPE_CONDITIONAL -> label to "Limited: ${item.conditionalBarringFactor}% for ${item.conditionalBarringTimeSeconds} s"
                    BarringInfo.BarringServiceInfo.BARRING_TYPE_UNCONDITIONAL -> label to "Closed"
                    else -> null
                }
            },
        )
        return listOfNotNull(service, FactGroup("Registered for", registrations), data, sim, access).filter { it.facts.isNotEmpty() }
    }

    /** The connection that mobile data runs over, also while Wi-Fi is in use. */
    private fun link(): List<Pair<String, String>> {
        @Suppress("DEPRECATION")
        val network = connectivity?.allNetworks?.firstOrNull { network ->
            connectivity.getNetworkCapabilities(network)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true
        } ?: return emptyList()
        val properties = connectivity.getLinkProperties(network) ?: return emptyList()
        val able = connectivity.getNetworkCapabilities(network)
        return listOfNotNull(
            properties.interfaceName?.let { "Interface" to it }, "Addresses" to properties.linkAddresses.joinToString("\n"), "DNS servers" to properties.dnsServers.joinToString("\n") { it.hostAddress.orEmpty() },
            if (Build.VERSION.SDK_INT >= 29 && properties.mtu > 0) "Largest packet (MTU)" to "${properties.mtu} bytes" else null,
            able?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }?.let { "Estimated download" to "${it / 1000} Mbps" }, able?.linkUpstreamBandwidthKbps?.takeIf { it > 0 }?.let { "Estimated upload" to "${it / 1000} Mbps" },
        ).filter { it.second.isNotBlank() }
    }

    private fun technology(type: Int, override: Int?): String {
        if (Build.VERSION.SDK_INT >= 30) {
            when (override) {
                TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> return "5G (with 4G anchor)"
                TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> return "4G+ (carrier aggregation)"
                TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> return "4G LTE Advanced Pro"
            }
            if (Build.VERSION.SDK_INT >= 31 && override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED) return "5G+ (advanced)"
        }
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G standalone"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA -> "3G HSPA"
            TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
            TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD -> "3G EV-DO"
            TelephonyManager.NETWORK_TYPE_EDGE -> "2G EDGE"
            TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_GSM -> "2G"
            TelephonyManager.NETWORK_TYPE_IWLAN -> "Calls over Wi-Fi"
            else -> ""
        }
    }

    private fun Int.known(): Int? = takeUnless { it == Int.MAX_VALUE || it == -1 }

    /** For values where -1 means something. */
    private fun Int.any(): Int? = takeUnless { it == Int.MAX_VALUE }

    private fun convert(info: CellInfo, slot: Int): Tower? {
        if (Build.VERSION.SDK_INT >= 29 && info is CellInfoNr) {
            val identity = info.cellIdentity as CellIdentityNr
            val signal = info.cellSignalStrength as CellSignalStrengthNr
            return Tower(
                Radio.NR, info.isRegistered, slot, identity.mccString.orEmpty(), identity.mncString.orEmpty(), identity.operatorAlphaLong?.toString().orEmpty(), identity.tac.known(),
                identity.nci.takeUnless { it == Long.MAX_VALUE || it <= 0 }, identity.pci.known(), identity.nrarfcn.known(),
                bands = if (Build.VERSION.SDK_INT >= 30) identity.bands.toList() else emptyList(),
                dbm = signal.dbm.known(), rsrp = signal.ssRsrp.known(), rsrq = signal.ssRsrq.known(), sinr = signal.ssSinr.any(),
                cqi = if (Build.VERSION.SDK_INT >= 31) signal.csiCqiReport.firstOrNull()?.known() else null, csiRsrp = signal.csiRsrp.known(), csiRsrq = signal.csiRsrq.known(), csiSinr = signal.csiSinr.any(),
                delayMicros = if (Build.VERSION.SDK_INT >= 34) signal.timingAdvanceMicros.known() else null, sharedWith = if (Build.VERSION.SDK_INT >= 30) others(identity.additionalPlmns) else emptyList(),
            ).with(info)
        }
        if (Build.VERSION.SDK_INT >= 29 && info is CellInfoTdscdma) {
            val identity = info.cellIdentity
            return Tower(
                Radio.TDSCDMA, info.isRegistered, slot, identity.mccString.orEmpty(), identity.mncString.orEmpty(), identity.operatorAlphaLong?.toString().orEmpty(), identity.lac.known(),
                identity.cid.known()?.toLong(), identity.cpid.known(), identity.uarfcn.known(), dbm = info.cellSignalStrength.dbm.known(),
            ).with(info)
        }
        val modern = Build.VERSION.SDK_INT >= 28
        return when (info) {
            is CellInfoLte -> {
                val identity: CellIdentityLte = info.cellIdentity
                val signal = info.cellSignalStrength
                Tower(
                    Radio.LTE, info.isRegistered, slot, if (modern) identity.mccString.orEmpty() else "", if (modern) identity.mncString.orEmpty() else "",
                    if (modern) identity.operatorAlphaLong?.toString().orEmpty() else "", identity.tac.known(), identity.ci.known()?.toLong(), identity.pci.known(), identity.earfcn.known(),
                    bands = if (Build.VERSION.SDK_INT >= 30) identity.bands.toList() else emptyList(),
                    bandwidthKhz = if (modern) identity.bandwidth.known() else null,
                    dbm = signal.dbm.known(), rsrp = signal.rsrp.known(), rsrq = signal.rsrq.known(), sinr = signal.rssnr.any(),
                    rssi = if (Build.VERSION.SDK_INT >= 29) signal.rssi.known() else null, cqi = signal.cqi.known(), timingAdvance = signal.timingAdvance.known(),
                    sharedWith = if (Build.VERSION.SDK_INT >= 30) others(identity.additionalPlmns) else emptyList(), closedGroup = if (Build.VERSION.SDK_INT >= 30) nameOf(identity.closedSubscriberGroupInfo) else "",
                )
            }
            is CellInfoWcdma -> {
                val identity = info.cellIdentity
                Tower(
                    Radio.WCDMA, info.isRegistered, slot, if (modern) identity.mccString.orEmpty() else "", if (modern) identity.mncString.orEmpty() else "",
                    if (modern) identity.operatorAlphaLong?.toString().orEmpty() else "", identity.lac.known(), identity.cid.known()?.toLong(), identity.psc.known(), identity.uarfcn.known(),
                    dbm = info.cellSignalStrength.dbm.known(), ecNo = if (Build.VERSION.SDK_INT >= 30) info.cellSignalStrength.ecNo.known() else null,
                    sharedWith = if (Build.VERSION.SDK_INT >= 30) others(identity.additionalPlmns) else emptyList(), closedGroup = if (Build.VERSION.SDK_INT >= 30) nameOf(identity.closedSubscriberGroupInfo) else "",
                )
            }
            is CellInfoGsm -> {
                val identity = info.cellIdentity
                Tower(
                    Radio.GSM, info.isRegistered, slot, if (modern) identity.mccString.orEmpty() else "", if (modern) identity.mncString.orEmpty() else "",
                    if (modern) identity.operatorAlphaLong?.toString().orEmpty() else "", identity.lac.known(), identity.cid.known()?.toLong(), identity.bsic.known(), identity.arfcn.known(),
                    dbm = info.cellSignalStrength.dbm.known(), timingAdvance = info.cellSignalStrength.timingAdvance.known(),
                    rssi = if (Build.VERSION.SDK_INT >= 30) info.cellSignalStrength.rssi.known() else null, bitErrors = if (Build.VERSION.SDK_INT >= 29) info.cellSignalStrength.bitErrorRate.known()?.takeIf { it <= 7 } else null,
                    sharedWith = if (Build.VERSION.SDK_INT >= 30) others(identity.additionalPlmns) else emptyList(),
                )
            }
            is CellInfoCdma -> Tower(
                Radio.CDMA, info.isRegistered, slot, mcc = "", mnc = info.cellIdentity.systemId.known()?.toString().orEmpty(), areaCode = info.cellIdentity.networkId.known(),
                cellId = info.cellIdentity.basestationId.known()?.toLong(), dbm = info.cellSignalStrength.dbm.known(),
            )
            else -> null
        }?.with(info)
    }

    private fun others(codes: Set<String>): List<String> = codes.map { if (it.length > 3) "${it.take(3)}-${it.drop(3)}" else it }

    @RequiresApi(30)
    private fun nameOf(group: ClosedSubscriberGroupInfo?): String = group?.let { "${it.homeNodebName} (${it.csgIdentity})".trim() }.orEmpty()

    /** What all kinds of cells have in common. */
    private fun Tower.with(info: CellInfo): Tower {
        val signal = if (Build.VERSION.SDK_INT >= 30) info.cellSignalStrength else null
        val role = if (Build.VERSION.SDK_INT < 28) null else when (info.cellConnectionStatus) {
            CellInfo.CONNECTION_PRIMARY_SERVING -> CellRole.PRIMARY
            CellInfo.CONNECTION_SECONDARY_SERVING -> CellRole.SECONDARY
            CellInfo.CONNECTION_NONE -> CellRole.NONE
            else -> null
        }
        // The 5G half of a connection with a 4G anchor is in use although nobody is registered there.
        return copy(serving = serving || role == CellRole.PRIMARY || role == CellRole.SECONDARY, role = role.takeUnless { it == CellRole.NONE && serving }, asu = signal?.asuLevel?.takeIf { it in 0..254 && it != 99 }, raw = "$info".replace("${Long.MAX_VALUE}", "unknown").replace("${Int.MAX_VALUE}", "unknown"))
    }
}
