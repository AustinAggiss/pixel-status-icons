package app.baricons.row

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telephony.CarrierConfigManager
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Collects [BarState] from public Android APIs between [start] and [stop]. Main thread only. */
class StateSource(private val context: Context) {
    private val _state = MutableStateFlow(BarState())
    val state: StateFlow<BarState> = _state

    private val handler = Handler(Looper.getMainLooper())
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifiManager = context.getSystemService(WifiManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val carrierConfig = context.getSystemService(CarrierConfigManager::class.java)
    private val carrierConfigListener =
        CarrierConfigManager.CarrierConfigChangeListener { _, id, _, _ -> simCallbacks[id]?.updateType() }
    private val subscriptions = context.getSystemService(SubscriptionManager::class.java)
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val wifiNetworks = mutableMapOf<Network, NetworkCapabilities>()
    private val vpnNetworks = mutableSetOf<Network>()
    private val simCallbacks = mutableMapOf<Int, SimCallback>()
    private var started = false
    private val ringerObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            updateSound()
        }
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(WIFI_AP_STATE_CHANGED)
            addAction(WifiManager.RSSI_CHANGED_ACTION)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        // Only the system may send these actions.
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        // Read now rather than when the sticky broadcast arrives, so the row never starts with the wrong battery.
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::updateBattery)
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.MODE_RINGER), false, ringerObserver,
        )

        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            wifiCallback, handler,
        )
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
            vpnCallback, handler,
        )
        connectivity.registerDefaultNetworkCallback(defaultCallback, handler)
        carrierConfig.registerCarrierConfigChangeListener(context.mainExecutor, carrierConfigListener)
        startSims()

        updateAlarm()
        updateSound()
        updateDataSaver()
        updateAirplane()
        updateBluetooth()
        updateBatteryExtras()
    }

    fun stop() {
        if (!started) return
        started = false
        context.unregisterReceiver(receiver)
        context.contentResolver.unregisterContentObserver(ringerObserver)
        listOf(wifiCallback, vpnCallback, defaultCallback).forEach(connectivity::unregisterNetworkCallback)
        carrierConfig.unregisterCarrierConfigChangeListener(carrierConfigListener)
        if (granted(Manifest.permission.READ_PHONE_STATE)) {
            subscriptions.removeOnSubscriptionsChangedListener(simListener)
        }
        simCallbacks.values.forEach { it.manager.unregisterTelephonyCallback(it) }
        simCallbacks.clear()
        wifiNetworks.clear()
        vpnNetworks.clear()
    }

    /** Picks up permissions granted since [start]. */
    fun restart() {
        if (!started) return
        stop()
        start()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> updateAlarm()
                Intent.ACTION_HEADSET_PLUG -> _state.update { it.copy(headset = intent.getIntExtra("state", 0) == 1) }
                ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED -> updateDataSaver()
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> updateSound()
                WIFI_AP_STATE_CHANGED ->
                    _state.update { it.copy(hotspot = intent.getIntExtra("wifi_state", 0) == WIFI_AP_STATE_ENABLED) }
                WifiManager.RSSI_CHANGED_ACTION -> updateWifi(intent.getIntExtra(WifiManager.EXTRA_NEW_RSSI, 0))
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> updateAirplane()
                Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> updateBatteryExtras()
                // Profiles settle a moment after the link does.
                else -> {
                    updateBluetooth()
                    handler.postDelayed(::updateBluetooth, 1500)
                }
            }
        }
    }

    private fun updateAlarm() = _state.update { it.copy(alarm = alarms.nextAlarmClock != null) }

    private fun updateSound() = _state.update {
        // AudioManager.ringerMode reports silent whenever Do Not Disturb is on. This is the user's own choice.
        val ringer = Settings.Global.getInt(context.contentResolver, Settings.Global.MODE_RINGER, AudioManager.RINGER_MODE_NORMAL)
        it.copy(
            mute = ringer == AudioManager.RINGER_MODE_SILENT,
            vibrate = ringer == AudioManager.RINGER_MODE_VIBRATE,
            dnd = notifications.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL,
        )
    }

    private fun updateDataSaver() = _state.update {
        it.copy(dataSaver = connectivity.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
    }

    private fun updateAirplane() = _state.update {
        it.copy(airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0)
    }

    @SuppressLint("MissingPermission")
    private fun updateBluetooth() {
        val connected = granted(Manifest.permission.BLUETOOTH_CONNECT) && bluetooth?.isEnabled == true &&
            btProfiles.any { bluetooth.getProfileConnectionState(it) == BluetoothProfile.STATE_CONNECTED }
        _state.update { it.copy(bluetooth = connected) }
    }

    // region Battery

    private fun updateBattery(i: Intent) {
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        _state.update {
            it.copy(
                battery = it.battery.copy(
                    level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale,
                    charging = plugged &&
                        (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL),
                    protecting = plugged && i.getIntExtra("android.os.extra.CHARGING_STATUS", 0) == CHARGING_LONG_LIFE,
                ),
            )
        }
    }

    private fun updateBatteryExtras() {
        _state.update { it.copy(battery = it.battery.copy(saver = power.isPowerSaveMode)) }
    }

    // endregion
    // region Networks

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            wifiNetworks[network] = caps
            updateWifi()
        }

        override fun onLost(network: Network) {
            wifiNetworks.remove(network)
            updateWifi()
        }
    }

    private fun updateWifi(freshRssi: Int = 0) {
        val caps = wifiNetworks.values.lastOrNull()
        _state.update { s ->
            if (caps == null) return@update s.copy(wifi = null)
            val rssi = if (freshRssi < 0) freshRssi else caps.signalStrength
            val level = if (rssi < 0 && rssi > -127) {
                wifiManager.calculateSignalLevel(rssi) * 4 / wifiManager.maxSignalLevel.coerceAtLeast(1)
            } else {
                s.wifi?.level ?: 4
            }
            s.copy(wifi = Wifi(level, caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))
        }
    }

    private val vpnCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            vpnNetworks += network
            _state.update { it.copy(vpn = true) }
        }

        override fun onLost(network: Network) {
            vpnNetworks -= network
            _state.update { it.copy(vpn = vpnNetworks.isNotEmpty()) }
        }
    }

    private val defaultCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            _state.update {
                // A VPN's capabilities include the transports it runs over.
                it.copy(
                    onMobileData = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                    dataSim = SubscriptionManager.getActiveDataSubscriptionId(),
                )
            }

        override fun onLost(network: Network) = _state.update { it.copy(onMobileData = false) }
    }

    // endregion
    // region Mobile

    @SuppressLint("MissingPermission")
    private fun startSims() {
        if (!granted(Manifest.permission.READ_PHONE_STATE)) return
        subscriptions.addOnSubscriptionsChangedListener(context.mainExecutor, simListener)
    }

    private val simListener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
        @SuppressLint("MissingPermission")
        override fun onSubscriptionsChanged() {
            val ids = subscriptions.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }.map { it.subscriptionId }
            (simCallbacks.keys - ids.toSet()).forEach { id ->
                simCallbacks.remove(id)?.let { it.manager.unregisterTelephonyCallback(it) }
            }
            _state.update { s -> s.copy(sims = ids.map { id -> s.sims.find { it.id == id } ?: Sim(id) }, dataSim = SubscriptionManager.getActiveDataSubscriptionId()) }
            for (id in ids - simCallbacks.keys) {
                val cb = SimCallback(id, telephony.createForSubscriptionId(id))
                simCallbacks[id] = cb
                cb.manager.registerTelephonyCallback(context.mainExecutor, cb)
            }
        }
    }

    private inner class SimCallback(private val id: Int, val manager: TelephonyManager) : TelephonyCallback(),
        TelephonyCallback.SignalStrengthsListener,
        TelephonyCallback.DisplayInfoListener,
        TelephonyCallback.ServiceStateListener {
        private var level = 0
        private var inService = true
        private var display: TelephonyDisplayInfo? = null

        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            level = signalStrength.level
            push { it.copy(level = if (inService) level else 0) }
        }

        override fun onServiceStateChanged(serviceState: ServiceState) {
            inService = serviceState.state == ServiceState.STATE_IN_SERVICE
            push { it.copy(level = if (inService) level else 0) }
        }

        override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
            display = info
            updateType()
        }

        /** Also called when the carrier's settings load, which can be after the first display info at boot. */
        fun updateType() {
            val info = display ?: return
            val config = runCatching {
                carrierConfig.getConfigForSubId(
                    id, CarrierConfigManager.KEY_SHOW_4G_FOR_LTE_DATA_ICON_BOOL, HIDE_LTE_PLUS,
                )
            }.getOrNull()
            val type = networkType(
                info.networkType, info.overrideNetworkType,
                showAs4g = config?.getBoolean(CarrierConfigManager.KEY_SHOW_4G_FOR_LTE_DATA_ICON_BOOL) ?: false,
                hidePlus = config?.getBoolean(HIDE_LTE_PLUS, true) ?: true,
            )
            push { it.copy(type = type) }
        }

        private fun push(change: (Sim) -> Sim) =
            _state.update { s -> s.copy(sims = s.sims.map { if (it.id == id) change(it) else it }) }
    }

    // endregion

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** `CarrierConfigManager.KEY_HIDE_LTE_PLUS_DATA_ICON_BOOL`. Android's default is true. */
        private const val HIDE_LTE_PLUS = "hide_lte_plus_data_icon_bool"
        private const val WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val WIFI_AP_STATE_ENABLED = 13
        private const val CHARGING_LONG_LIFE = 4
        private const val HID_HOST = 4

        private val btProfiles = listOf(
            BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.HEARING_AID,
            BluetoothProfile.LE_AUDIO, HID_HOST,
        )

        /** Follows SettingsLib's `MobileMappings.mapIconSets`, so the label matches the one in the shade. */
        fun networkType(type: Int, override: Int, showAs4g: Boolean, hidePlus: Boolean): NetworkType? = when (override) {
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> NetworkType.G5_PLUS
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> NetworkType.G5
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> when {
                hidePlus -> if (showAs4g) NetworkType.G4 else NetworkType.LTE
                else -> if (showAs4g) NetworkType.G4_PLUS else NetworkType.LTE_PLUS
            }
            // Stock draws "5Ge" here (AT&T only), which has no artwork in this app.
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO ->
                if (showAs4g) NetworkType.G4_PLUS else NetworkType.LTE_PLUS
            else -> when (type) {
                TelephonyManager.NETWORK_TYPE_NR -> NetworkType.G5
                TelephonyManager.NETWORK_TYPE_LTE -> if (showAs4g) NetworkType.G4 else NetworkType.LTE
                TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA,
                TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_HSPAP,
                -> NetworkType.G3
                else -> null
            }
        }
    }
}
