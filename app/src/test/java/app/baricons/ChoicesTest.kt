package app.baricons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChoicesTest {
    private val stock = Choices()

    @Test fun `stock needs nothing running`() {
        assertFalse(stock.needsService)
        assertEquals(0, stock.disableFlags)
    }

    @Test fun `hiding an icon that has a setting needs no row`() =
        assertFalse(stock.copy(hidden = stock.hidden + Icon.WIFI + Icon.MOBILE).needsRow)

    @Test fun `hiding any other icon needs the row`() =
        assertTrue(stock.copy(hidden = stock.hidden + Icon.BLUETOOTH).needsRow)

    @Test fun `showing the alarm Pixel hides needs the row`() =
        assertTrue(stock.copy(hidden = stock.hidden - Icon.ALARM).needsRow)

    @Test fun `hiding the clock leaves the stock icons alone`() =
        assertEquals(Choices.DISABLE_CLOCK, stock.copy(hideClock = true).disableFlags)
}
