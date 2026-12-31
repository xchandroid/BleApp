package app.bleapp.core.protocol

import app.bleapp.core.model.AdvertisedProfile
import app.bleapp.core.model.Gender
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvertiseCodecTest {
    @Test
    fun `round trips all profile fields through uuid`() {
        val profile = AdvertisedProfile(
            gender = Gender.FEMALE,
            age = 27,
            ageVisible = true,
            avatarId = 42,
            intentMask = 0b0101,
            interestsMask = 0b1000_0000_0000_0101,
            shortCode = "A7K",
            nonce = 0xBEEF,
        )
        val bytes = AdvertiseCodec.encode(profile)
        assertEquals(16, bytes.size)
        assertEquals(0x42, bytes[0].toInt() and 0xFF)
        assertEquals(0x41, bytes[3].toInt() and 0xFF)

        val decoded = AdvertiseCodec.decode(bytes)
        assertEquals(profile, decoded)
        assertEquals(profile, AdvertiseCodec.decodeUuid(AdvertiseCodec.encodeUuid(profile)))
    }

    @Test
    fun `hidden age is not leaked in advertising payload`() {
        val profile = AdvertisedProfile(
            gender = Gender.SECRET,
            age = 33,
            ageVisible = false,
            avatarId = 3,
            intentMask = 0,
            interestsMask = 0,
            shortCode = "000",
            nonce = 1,
        )
        val decoded = AdvertiseCodec.decode(AdvertiseCodec.encode(profile))
        assertNotNull(decoded)
        assertFalse(decoded!!.ageVisible)
        assertEquals(0, decoded.age)
        assertEquals(Gender.SECRET, decoded.gender)
    }

    @Test
    fun `uuid string round trips and fits legacy advertising budget`() {
        val profile = AdvertisedProfile(Gender.MALE, 25, true, 1, 1, 1, "APZ", 2)
        val bytes = AdvertiseCodec.encode(profile)
        val text = AdvertiseCodec.toUuidString(bytes)
        assertEquals(36, text.length)
        assertTrue(text.startsWith("424c4541-"))
        assertArrayEquals(bytes, AdvertiseCodec.fromUuidString(text))
        assertArrayEquals(bytes, AdvertiseCodec.fromUuidString(text.uppercase()))

        // Flags AD structure (3 bytes) + complete 128-bit UUID list (2 + 16 bytes) = 21 of 31 bytes.
        assertEquals(21, 3 + 2 + bytes.size)
    }

    @Test
    fun `rejects foreign or malformed payloads`() {
        val valid = AdvertiseCodec.encode(AdvertisedProfile(Gender.MALE, 25, true, 1, 1, 1, "APZ", 2))
        assertNull(AdvertiseCodec.decode(ByteArray(15)))
        val foreign = valid.copyOf().also { it[0] = 0x00 }
        assertNull(AdvertiseCodec.decode(foreign))
        val wrongVersion = valid.copyOf().also { it[4] = (it[4].toInt() and 0x0F).toByte() }
        assertNull(AdvertiseCodec.decode(wrongVersion))
        assertNull(AdvertiseCodec.fromUuidString("not-a-uuid"))
    }

    @Test
    fun `short codes match shared fnv vectors`() {
        assertEquals("EJZ", ShortCodes.fromNickname("新用户"))
        assertEquals("APZ", ShortCodes.fromNickname("Alice"))
        assertEquals("QLH", ShortCodes.fromNickname("test"))
        assertEquals("A7K", ShortCodes.encode(ShortCodes.toValue("A7K")!!))
        assertEquals("000", ShortCodes.encode(0))
        assertEquals(46655, ShortCodes.toValue("ZZZ"))
        assertNull(ShortCodes.toValue("A7"))
        assertNull(ShortCodes.toValue("A-K"))
    }
}
