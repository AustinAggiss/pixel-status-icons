package app.baricons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HideListTest {
    @Test fun `hiding from unset keeps the system default`() =
        assertEquals("rotate,headset,wifi", HideList.with(null, "wifi", true))

    @Test fun `showing the last icon removes the setting`() =
        assertNull(HideList.with("rotate,headset,wifi", "wifi", false))

    @Test fun `other apps' entries survive`() =
        assertEquals("bluetooth,mobile", HideList.with("bluetooth,wifi,mobile", "wifi", false))

    @Test fun `hiding twice doesn't duplicate`() =
        assertEquals("bluetooth,wifi", HideList.with("bluetooth,wifi", "wifi", true))

    @Test fun `an empty setting hides nothing and stays that way`() {
        assertTrue(HideList.parse("").isEmpty())
        assertEquals("", HideList.with("wifi", "wifi", false))
    }
}
