package app.x3pro.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Peer matching / device-type classification (v1.6.6): the wireless layer's pure decisions. */
class NearbyDevicesTest {

    private val remembered = RememberedCar("Emgrand", "AA:BB:CC:DD:EE:FF")

    @Test
    fun `findCar matches by address, then by name, then gives up`() {
        val match = NearbyDevice("Emgrand", "aa:bb:cc:dd:ee:ff", isCar = true)
        assertEquals(CarMatch.Found(match), findCar(listOf(match), remembered))
        val sameName = NearbyDevice("Emgrand", "11:22:33:44:55:66", isCar = true)
        assertEquals(CarMatch.SameName(sameName), findCar(listOf(sameName), remembered))
        assertEquals(CarMatch.None, findCar(listOf(NearbyDevice("Phone", "00:00:00:00:00:01", false)), remembered))
    }

    @Test
    fun `WPS categories 7 and 8 are the car, anything else is not`() {
        assertTrue(isCarType("7-0050F204-1"))
        assertTrue(isCarType("8-0050F204-5"))
        assertEquals(false, isCarType("1-0050F204-1"))
        assertEquals(false, isCarType(null))
    }

    @Test
    fun `listOrder puts the remembered car first, then cars, then the rest by name`() {
        val phone = NearbyDevice("Samsung", "00:00:00:00:00:01", false)
        val car = NearbyDevice("Emgrand2", "00:00:00:00:00:02", true)
        val mine = NearbyDevice("Emgrand", "AA:BB:CC:DD:EE:FF", true)
        assertEquals(listOf(mine, car, phone), listOrder(listOf(phone, car, mine), remembered))
        // No remembered car: cars first (both Emgrand devices), then the phone.
        assertEquals(listOf(mine, car, phone), listOrder(listOf(phone, mine, car), null))
    }
}
