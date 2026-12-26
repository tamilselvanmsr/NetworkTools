package io.github.tamilselvanmsr.networktools.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.tamilselvanmsr.networktools.core.cell.MobileCountries
import io.github.tamilselvanmsr.networktools.core.cell.Radio
import io.github.tamilselvanmsr.networktools.core.cell.Tower
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.awaitClose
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
)

data class CellSnapshot(val sims: List<SimStatus>, val towers: List<Tower>, val hasTelephony: Boolean = true)

class CellSource(private val context: Context) {
    private val telephony = context.getSystemService(TelephonyManager::class.java)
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
        val overrides = HashMap<Int, Int>()
        val callbacks = if (Build.VERSION.SDK_INT >= 31 && granted(Manifest.permission.READ_PHONE_STATE)) {
            managers.map { (slot, manager) ->
                val callback = DisplayListener { overrides[slot] = it }
                runCatching { manager.registerTelephonyCallback(context.mainExecutor, callback) }
                manager to callback
            }
        } else {
            emptyList()
        }
        launch {
            val remembered = LinkedHashMap<String, Pair<Tower, Long>>()
            while (true) {
                val now = System.currentTimeMillis()
                val sims = managers.map { (slot, manager) -> status(slot, manager, overrides[slot]) }
                for ((slot, manager) in managers) {
                    remembered.replaceAll { _, value -> value.copy(first = value.first.copy(serving = value.first.serving && value.first.sim != slot)) }
                    for (info in cells(manager)) convert(info, slot)?.let { remembered[it.key] = it to now }
                }
                // Neighbours come and go between readings, so keep them on screen for a while.
                remembered.values.removeAll { now - it.second > if (aggressive) 60_000 else 15_000 }
                val towers = remembered.values.map { (tower, at) -> tower.copy(ageMs = now - at) }
                trySend(CellSnapshot(sims, towers.sortedWith(compareByDescending<Tower> { it.serving }.thenByDescending { it.cellId != null }.thenByDescending { it.dbm ?: -999 })))
                delay(if (aggressive) 2_000 else 6_000)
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
    private fun status(slot: Int, manager: TelephonyManager, override: Int?): SimStatus {
        val code = manager.networkOperator.orEmpty()
        val type = if (granted(Manifest.permission.READ_PHONE_STATE)) runCatching { manager.dataNetworkType }.getOrDefault(0) else 0
        val bandwidths = if (Build.VERSION.SDK_INT >= 28) runCatching { manager.serviceState?.cellBandwidths?.toList() }.getOrNull().orEmpty() else emptyList()
        return SimStatus(
            slot, manager.simOperatorName.orEmpty(), manager.networkOperatorName.orEmpty(), code, MobileCountries.nameOf(code.take(3)), technology(type, override), manager.isNetworkRoaming,
            manager.simOperator.orEmpty(), bandwidths.filter { it in 1..<Int.MAX_VALUE },
        )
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

    private fun convert(info: CellInfo, slot: Int): Tower? {
        if (Build.VERSION.SDK_INT >= 29 && info is CellInfoNr) {
            val identity = info.cellIdentity as CellIdentityNr
            val signal = info.cellSignalStrength as CellSignalStrengthNr
            return Tower(
                Radio.NR, info.isRegistered, slot, identity.mccString.orEmpty(), identity.mncString.orEmpty(), identity.operatorAlphaLong?.toString().orEmpty(), identity.tac.known(),
                identity.nci.takeUnless { it == Long.MAX_VALUE || it <= 0 }, identity.pci.known(), identity.nrarfcn.known(),
                bands = if (Build.VERSION.SDK_INT >= 30) identity.bands.toList() else emptyList(),
                dbm = signal.dbm.known(), rsrp = signal.ssRsrp.known(), rsrq = signal.ssRsrq.known(), sinr = signal.ssSinr.known(),
            )
        }
        if (Build.VERSION.SDK_INT >= 29 && info is CellInfoTdscdma) {
            val identity = info.cellIdentity
            return Tower(
                Radio.TDSCDMA, info.isRegistered, slot, identity.mccString.orEmpty(), identity.mncString.orEmpty(), identity.operatorAlphaLong?.toString().orEmpty(), identity.lac.known(),
                identity.cid.known()?.toLong(), identity.cpid.known(), identity.uarfcn.known(), dbm = info.cellSignalStrength.dbm.known(),
            )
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
                    dbm = signal.dbm.known(), rsrp = signal.rsrp.known(), rsrq = signal.rsrq.known(), sinr = signal.rssnr.known(),
                    rssi = if (Build.VERSION.SDK_INT >= 29) signal.rssi.known() else null, cqi = signal.cqi.known(), timingAdvance = signal.timingAdvance.known(),
                )
            }
            is CellInfoWcdma -> {
                val identity = info.cellIdentity
                Tower(
                    Radio.WCDMA, info.isRegistered, slot, if (modern) identity.mccString.orEmpty() else "", if (modern) identity.mncString.orEmpty() else "",
                    if (modern) identity.operatorAlphaLong?.toString().orEmpty() else "", identity.lac.known(), identity.cid.known()?.toLong(), identity.psc.known(), identity.uarfcn.known(),
                    dbm = info.cellSignalStrength.dbm.known(),
                )
            }
            is CellInfoGsm -> {
                val identity = info.cellIdentity
                Tower(
                    Radio.GSM, info.isRegistered, slot, if (modern) identity.mccString.orEmpty() else "", if (modern) identity.mncString.orEmpty() else "",
                    if (modern) identity.operatorAlphaLong?.toString().orEmpty() else "", identity.lac.known(), identity.cid.known()?.toLong(), identity.bsic.known(), identity.arfcn.known(),
                    dbm = info.cellSignalStrength.dbm.known(), timingAdvance = info.cellSignalStrength.timingAdvance.known(),
                )
            }
            is CellInfoCdma -> Tower(
                Radio.CDMA, info.isRegistered, slot, mcc = "", mnc = info.cellIdentity.systemId.known()?.toString().orEmpty(), areaCode = info.cellIdentity.networkId.known(),
                cellId = info.cellIdentity.basestationId.known()?.toLong(), dbm = info.cellSignalStrength.dbm.known(),
            )
            else -> null
        }
    }
}
