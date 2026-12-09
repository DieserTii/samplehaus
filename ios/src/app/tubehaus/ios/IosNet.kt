package app.tubehaus.ios

import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_t
import platform.Network.nw_path_uses_interface_type
import platform.Network.nw_interface_type_cellular
import kotlin.concurrent.Volatile

/**
 * SampleHaus: ist das Gerät im WLAN (oder Ethernet), nicht im Mobilfunknetz.
 * Die Farbwelle darf dann automatisch vorab berechnet werden, ohne Mobilfunkvolumen zu verbrauchen.
 */
object IosNet {

    @Volatile
    private var unmetered = true

    // der Monitor bleibt als Objektvariable stark referenziert, sonst liefert er keine Updates mehr
    private val monitor = nw_path_monitor_create()

    init {
        try {
            nw_path_monitor_set_update_handler(monitor) { path: nw_path_t? ->
                unmetered = path != null &&
                    nw_path_get_status(path) == nw_path_status_satisfied &&
                    !nw_path_uses_interface_type(path, nw_interface_type_cellular)
            }
            nw_path_monitor_start(monitor)
        } catch (_: Exception) {
            // ohne Netzwerk-Framework gilt: WLAN angenommen
        }
    }

    val onWifi: Boolean get() = unmetered
}
