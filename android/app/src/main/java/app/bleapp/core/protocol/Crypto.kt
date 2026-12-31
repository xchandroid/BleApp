package app.bleapp.core.protocol

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Ephemeral P-256 ECDH + HKDF-SHA256 + AES-256-GCM, mirrored by CryptoKit on iOS.
 * Wire format of an encrypted payload: nonce(12) || ciphertext || tag(16).
 */
object Crypto {
    private const val CURVE = "secp256r1"
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private const val KEY_SIZE = 32

    private val SALT = "BleApp/v1/salt".toByteArray(Charsets.UTF_8)
    private val INFO = "BleApp/v1/aes256gcm".toByteArray(Charsets.UTF_8)
    private val random = SecureRandom()

    class Session {
        private val keyPair: KeyPair = generateKeyPair()
        private var sessionKey: SecretKey? = null

        val publicKeyRaw: ByteArray = rawPublicKey(keyPair.public as ECPublicKey)

        val hasKey: Boolean get() = sessionKey != null

        fun deriveKey(peerPublicKeyRaw: ByteArray) {
            sessionKey = deriveAesKey(keyPair.private, peerPublicKeyRaw)
        }

        fun encrypt(plaintext: ByteArray, aad: ByteArray): ByteArray {
            val key = sessionKey ?: error("session key not derived")
            return aesGcmEncrypt(key, plaintext, aad)
        }

        fun decrypt(payload: ByteArray, aad: ByteArray): ByteArray {
            val key = sessionKey ?: error("session key not derived")
            return aesGcmDecrypt(key, payload, aad)
        }
    }

    fun randomNonce16(): Int = random.nextInt(0x10000)

    private fun generateKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec(CURVE))
        }.generateKeyPair()

    fun rawPublicKey(publicKey: ECPublicKey): ByteArray {
        val out = ByteArray(65)
        out[0] = 0x04
        writeFixed(publicKey.w.affineX, out, 1, 32)
        writeFixed(publicKey.w.affineY, out, 33, 32)
        return out
    }

    fun parseRawPublicKey(raw: ByteArray): ECPublicKey {
        require(raw.size == 65 && raw[0].toInt() == 0x04) { "invalid public key" }
        val x = BigInteger(1, raw.copyOfRange(1, 33))
        val y = BigInteger(1, raw.copyOfRange(33, 65))
        val params = AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec(CURVE))
        }.getParameterSpec(ECParameterSpec::class.java)
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params)) as ECPublicKey
    }

    fun deriveAesKey(privateKey: PrivateKey, peerPublicKeyRaw: ByteArray): SecretKey {
        val peer = parseRawPublicKey(peerPublicKeyRaw)
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peer, true)
        val shared = padOrTrim(agreement.generateSecret(), KEY_SIZE)
        return SecretKeySpec(hkdfSha256(shared, SALT, INFO, KEY_SIZE), "AES")
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        mac.init(SecretKeySpec(effectiveSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val output = ByteArrayOutputStream()
        var previous = ByteArray(0)
        var counter = 1
        while (output.size() < length) {
            mac.reset()
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            output.write(previous)
            counter++
        }
        return output.toByteArray().copyOf(length)
    }

    fun aesGcmEncrypt(key: SecretKey, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_SIZE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return nonce + ciphertext
    }

    fun aesGcmDecrypt(key: SecretKey, payload: ByteArray, aad: ByteArray): ByteArray {
        require(payload.size >= NONCE_SIZE + TAG_BITS / 8) { "payload too short" }
        val nonce = payload.copyOfRange(0, NONCE_SIZE)
        val ciphertext = payload.copyOfRange(NONCE_SIZE, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun writeFixed(value: BigInteger, target: ByteArray, offset: Int, length: Int) {
        val bytes = value.toByteArray()
        var sourceStart = 0
        if (bytes.size > length) sourceStart = bytes.size - length
        val sourceLength = bytes.size - sourceStart
        target.fill(0, offset, offset + length)
        System.arraycopy(bytes, sourceStart, target, offset + length - sourceLength, sourceLength)
    }

    private fun padOrTrim(value: ByteArray, length: Int): ByteArray {
        if (value.size == length) return value
        val out = ByteArray(length)
        if (value.size > length) {
            System.arraycopy(value, value.size - length, out, 0, length)
        } else {
            System.arraycopy(value, 0, out, length - value.size, value.size)
        }
        return out
    }
}
