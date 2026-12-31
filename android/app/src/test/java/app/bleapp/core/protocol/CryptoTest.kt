package app.bleapp.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.AEADBadTagException

class CryptoTest {
    @Test
    fun `two sessions derive same key and exchange encrypted text both ways`() {
        val alice = Crypto.Session()
        val bob = Crypto.Session()
        alice.deriveKey(bob.publicKeyRaw)
        bob.deriveKey(alice.publicKeyRaw)

        val aad = FrameProtocol.aad(FrameProtocol.Type.TEXT, 42)
        val ciphertext = alice.encrypt("你好 Bob".toByteArray(), aad)
        assertFalse(ciphertext.contentEquals("你好 Bob".toByteArray()))
        assertArrayEquals("你好 Bob".toByteArray(), bob.decrypt(ciphertext, aad))

        val reply = bob.encrypt("hi Alice".toByteArray(), aad)
        assertArrayEquals("hi Alice".toByteArray(), alice.decrypt(reply, aad))
    }

    @Test(expected = AEADBadTagException::class)
    fun `tampered ciphertext is rejected`() {
        val alice = Crypto.Session()
        val bob = Crypto.Session()
        alice.deriveKey(bob.publicKeyRaw)
        bob.deriveKey(alice.publicKeyRaw)
        val aad = FrameProtocol.aad(FrameProtocol.Type.TEXT, 1)
        val ciphertext = alice.encrypt("secret".toByteArray(), aad)
        ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 0x01).toByte()
        bob.decrypt(ciphertext, aad)
    }

    @Test(expected = AEADBadTagException::class)
    fun `wrong message id in aad is rejected`() {
        val alice = Crypto.Session()
        val bob = Crypto.Session()
        alice.deriveKey(bob.publicKeyRaw)
        bob.deriveKey(alice.publicKeyRaw)
        val ciphertext = alice.encrypt("secret".toByteArray(), FrameProtocol.aad(FrameProtocol.Type.TEXT, 1))
        bob.decrypt(ciphertext, FrameProtocol.aad(FrameProtocol.Type.TEXT, 2))
    }

    @Test
    fun `raw public keys are uncompressed 65 byte points`() {
        val session = Crypto.Session()
        assertTrue(session.publicKeyRaw.size == 65)
        assertTrue(session.publicKeyRaw[0].toInt() == 0x04)
        val parsed = Crypto.parseRawPublicKey(session.publicKeyRaw)
        assertArrayEquals(session.publicKeyRaw, Crypto.rawPublicKey(parsed))
    }

    @Test
    fun `hello payload round trips profile and public key`() {
        val profile = app.bleapp.core.model.Profile(
            deviceId = "device-1",
            nickname = "阿K",
            shortCode = "A7K",
            gender = app.bleapp.core.model.Gender.MALE,
            age = 26,
            ageVisible = true,
            avatarId = 9,
            intentMask = 3,
            interestsMask = 0x0015,
        )
        val publicKey = Crypto.Session().publicKeyRaw
        val encoded = HelloCodec.encode(profile, publicKey)
        val decoded = HelloCodec.decode(encoded)
        assertNotNull(decoded)
        assertArrayEquals(profile.let { listOf(it.deviceId, it.nickname, it.shortCode, it.gender.wire, it.age, it.ageVisible, it.avatarId, it.intentMask, it.interestsMask) }.toTypedArray(), decoded!!.profile.let { listOf(it.deviceId, it.nickname, it.shortCode, it.gender.wire, it.age, it.ageVisible, it.avatarId, it.intentMask, it.interestsMask) }.toTypedArray())
        assertArrayEquals(publicKey, decoded.publicKey)
        assertArrayEquals(publicKey, Base64.getDecoder().decode(Base64.getEncoder().encodeToString(publicKey)))
    }
}
