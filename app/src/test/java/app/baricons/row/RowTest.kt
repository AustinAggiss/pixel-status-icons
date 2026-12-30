package app.baricons.row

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
}
