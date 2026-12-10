package com.music.myusiq.utils.backup

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** The password did not open this file. */
class WrongPasswordException : Exception("Backup password does not match")

/**
 * AES/CBC encryption for backup files, in a form a plain JVM test can run.
 *
 * Layout of an encrypted file:
 *   "MYSQENC1" (8 bytes) | salt (16) | iv (16) | AES/CBC/PKCS5 ciphertext
 *
 * The tag lets the reader tell an encrypted file from a plain JSON one, so a
 * wrong password is reported as such instead of being read as text.
 */
object BackupCrypto {

    private const val TAG = "MYSQENC1"
    private val TAG_BYTES = TAG.toByteArray(Charsets.US_ASCII)
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 16
    private const val KEY_BITS = 256
    private const val ITERATIONS = 65536
    private const val HEADER_SIZE = 8

    fun isEncrypted(bytes: ByteArray): Boolean {
        if (bytes.size <= HEADER_SIZE) return false
        return TAG_BYTES.indices.all { bytes[it] == TAG_BYTES[it] }
    }

    fun encrypt(plain: ByteArray, password: String): ByteArray {
        val salt = ByteArray(SALT_SIZE).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), IvParameterSpec(iv))
        val body = cipher.doFinal(plain)

        val out = ByteArray(HEADER_SIZE + SALT_SIZE + IV_SIZE + body.size)
        System.arraycopy(TAG_BYTES, 0, out, 0, HEADER_SIZE)
        System.arraycopy(salt, 0, out, HEADER_SIZE, SALT_SIZE)
        System.arraycopy(iv, 0, out, HEADER_SIZE + SALT_SIZE, IV_SIZE)
        System.arraycopy(body, 0, out, HEADER_SIZE + SALT_SIZE + IV_SIZE, body.size)
        return out
    }

    /** @throws WrongPasswordException when the password or the file is bad. */
    fun decrypt(bytes: ByteArray, password: String): ByteArray {
        if (!isEncrypted(bytes)) throw WrongPasswordException()
        val salt = bytes.copyOfRange(HEADER_SIZE, HEADER_SIZE + SALT_SIZE)
        val iv = bytes.copyOfRange(HEADER_SIZE + SALT_SIZE, HEADER_SIZE + SALT_SIZE + IV_SIZE)
        val body = bytes.copyOfRange(HEADER_SIZE + SALT_SIZE + IV_SIZE, bytes.size)
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt), IvParameterSpec(iv))
            cipher.doFinal(body)
        } catch (e: Exception) {
            throw WrongPasswordException()
        }
    }

    /**
     * Reads a file written by 1.8.2 and older: salt | iv | ciphertext, no tag.
     * Those files give no way to check the password, so a bad password fails here.
     */
    fun decryptLegacy(bytes: ByteArray, password: String): ByteArray {
        if (bytes.size < SALT_SIZE + IV_SIZE) throw WrongPasswordException()
        val salt = bytes.copyOfRange(0, SALT_SIZE)
        val iv = bytes.copyOfRange(SALT_SIZE, SALT_SIZE + IV_SIZE)
        val body = bytes.copyOfRange(SALT_SIZE + IV_SIZE, bytes.size)
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt), IvParameterSpec(iv))
            cipher.doFinal(body)
        } catch (e: Exception) {
            throw WrongPasswordException()
        }
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }
}
