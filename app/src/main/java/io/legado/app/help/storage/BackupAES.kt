package io.legado.app.help.storage

import cn.hutool.core.codec.Base64
import cn.hutool.crypto.symmetric.AES
import io.legado.app.utils.MD5Utils
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupAES(password: String?) {

    private val rawPassword = password.orEmpty()
    private val legacyAes: AES by lazy {
        AES(MD5Utils.md5Encode(rawPassword).encodeToByteArray(0, 16))
    }

    fun encryptBase64(data: String): String {
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val key = pbkdf2HmacSha256(
            rawPassword.toByteArray(Charsets.UTF_8),
            salt,
            PBKDF2_ITERATIONS,
            KEY_BYTES,
        )
        val cipher = Cipher.getInstance(GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(V2_PREFIX.toByteArray(Charsets.US_ASCII))
        }
        val cipherBytes = cipher.doFinal(data.toByteArray(Charsets.UTF_8))
        val envelope = ByteBuffer.allocate(salt.size + iv.size + cipherBytes.size)
            .put(salt)
            .put(iv)
            .put(cipherBytes)
            .array()
        return V2_PREFIX + Base64.encode(envelope)
    }

    fun decryptStr(data: String): String {
        if (!data.startsWith(V2_PREFIX)) {
            return legacyAes.decryptStr(data)
        }
        val envelope = Base64.decode(data.removePrefix(V2_PREFIX))
        require(envelope.size >= SALT_BYTES + IV_BYTES + GCM_TAG_BYTES) {
            "Invalid v2 encrypted backup payload"
        }
        val salt = envelope.copyOfRange(0, SALT_BYTES)
        val iv = envelope.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val cipherBytes = envelope.copyOfRange(SALT_BYTES + IV_BYTES, envelope.size)
        val key = pbkdf2HmacSha256(
            rawPassword.toByteArray(Charsets.UTF_8),
            salt,
            PBKDF2_ITERATIONS,
            KEY_BYTES,
        )
        val cipher = Cipher.getInstance(GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(V2_PREFIX.toByteArray(Charsets.US_ASCII))
        }
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    companion object {
        const val V2_PREFIX = "v2:"
        private const val GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val KEY_BYTES = 32
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
        private const val PBKDF2_ITERATIONS = 100_000
        private val secureRandom = SecureRandom()

        /**
         * Pure-JVM RFC 2898 PBKDF2-HMAC-SHA256 so API 23-25 devices behave identically to API 26+.
         */
        internal fun pbkdf2HmacSha256(
            password: ByteArray,
            salt: ByteArray,
            iterations: Int,
            keyLength: Int,
        ): ByteArray {
            require(iterations > 0 && keyLength > 0)
            val mac = Mac.getInstance("HmacSHA256")
            val secretKey = if (password.isEmpty()) ByteArray(1) else password
            mac.init(SecretKeySpec(secretKey, "HmacSHA256"))
            val hashLen = mac.macLength
            val blocks = (keyLength + hashLen - 1) / hashLen
            val output = ByteArray(blocks * hashLen)
            val saltWithIndex = ByteArray(salt.size + 4)
            System.arraycopy(salt, 0, saltWithIndex, 0, salt.size)
            for (block in 1..blocks) {
                saltWithIndex[salt.size] = ((block ushr 24) and 0xFF).toByte()
                saltWithIndex[salt.size + 1] = ((block ushr 16) and 0xFF).toByte()
                saltWithIndex[salt.size + 2] = ((block ushr 8) and 0xFF).toByte()
                saltWithIndex[salt.size + 3] = (block and 0xFF).toByte()
                var u = mac.doFinal(saltWithIndex)
                val t = u.copyOf()
                for (i in 2..iterations) {
                    u = mac.doFinal(u)
                    for (j in t.indices) {
                        t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                    }
                }
                System.arraycopy(t, 0, output, (block - 1) * hashLen, hashLen)
            }
            return output.copyOf(keyLength)
        }
    }
}
