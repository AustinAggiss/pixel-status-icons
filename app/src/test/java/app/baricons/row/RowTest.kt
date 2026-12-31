package app.baricons.row

import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import app.baricons.Icon
import org.junit.Assert.assertEquals
import org.junit.Test

class RowTest {
    private val busy = BarState(
        alarm = true, bluetooth = true, dnd = true, wifi = Wifi(3, true), sims = listOf(Sim(1, 4)),
    )

    @Test fun `draws active icons in system order, minus hidden ones`() =
        assertEquals(
            listOf(Icon.DND, Icon.MOBILE, Icon.WIFI, Icon.BATTERY),
            RowView.visibleIcons(busy, setOf(Icon.ALARM, Icon.BLUETOOTH)),
        )

    @Test fun `aeroplane mode replaces the signal`() =
        assertEquals(
            listOf(Icon.WIFI, Icon.AIRPLANE, Icon.BATTERY),
            RowView.visibleIcons(BarState(airplane = true, wifi = Wifi(1, true), sims = listOf(Sim(1))), emptySet()),
        )

    @Test fun `4G+ shows only when the carrier doesn't hide the plus`() {
        fun label(showAs4g: Boolean, hidePlus: Boolean) = StateSource.networkType(
            TelephonyManager.NETWORK_TYPE_LTE, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA, showAs4g, hidePlus,
        )
        assertEquals(NetworkType.G4, label(showAs4g = true, hidePlus = true))
        assertEquals(NetworkType.G4_PLUS, label(showAs4g = true, hidePlus = false))
        assertEquals(NetworkType.LTE, label(showAs4g = false, hidePlus = true))
        assertEquals(NetworkType.LTE_PLUS, label(showAs4g = false, hidePlus = false))
    }
}
