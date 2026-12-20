package app.x3pro.settings

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Per-profile reconnect policy parsing: clamp ranges and absent/malformed
 * handling. The service falls back to defaults when this returns null.
 */
class CarProfilesReconnectPolicyTest {

    @Test
    fun `absent policy keys mean no policy`() {
        assertNull(CarProfiles.parseReconnectPolicy(JSONObject()))
        assertNull(CarProfiles.parseReconnectPolicy(JSONObject().put("video_bitrate_kbps", 8)))
    }

    @Test
    fun `valid policy round-trips`() {
        val json = JSONObject()
            .put(CarProfiles.KEY_RECONNECT_MAX_ATTEMPTS, 6)
            .put(CarProfiles.KEY_RECONNECT_BASE_DELAY_MS, 3000L)
        assertEquals(6 to 3000L, CarProfiles.parseReconnectPolicy(json))
    }

    @Test
    fun `out-of-range attempt count is rejected`() {
        assertNull(CarProfiles.parseReconnectPolicy(JSONObject().put(CarProfiles.KEY_RECONNECT_MAX_ATTEMPTS, 0)))
        assertNull(CarProfiles.parseReconnectPolicy(JSONObject().put(CarProfiles.KEY_RECONNECT_MAX_ATTEMPTS, 21)))
    }

    @Test
    fun `base delay is clamped to sane bounds`() {
        val json = JSONObject()
            .put(CarProfiles.KEY_RECONNECT_MAX_ATTEMPTS, 5)
            .put(CarProfiles.KEY_RECONNECT_BASE_DELAY_MS, 99_999_999L)
        assertEquals(5 to 30_000L, CarProfiles.parseReconnectPolicy(json))

        val negative = JSONObject()
            .put(CarProfiles.KEY_RECONNECT_MAX_ATTEMPTS, 5)
            .put(CarProfiles.KEY_RECONNECT_BASE_DELAY_MS, -10L)
        assertEquals(5 to 0L, CarProfiles.parseReconnectPolicy(negative))
    }

    @Test
    fun `missing base delay defaults to zero`() {
        val json = JSONObject().put(CarProfiles.KEY_RECONNECT_MAX_ATTEMPTS, 4)
        assertEquals(4 to 0L, CarProfiles.parseReconnectPolicy(json))
    }
}