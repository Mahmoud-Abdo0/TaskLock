package com.tasklock.app.data

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object Pbkdf2 {
    const val ITERATIONS = 600_000
    const val SALT_BYTES = 16

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

    fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

/** Salted, slow password hashes. The password itself is never stored or logged. */
object PasswordHasher {
    data class Hash(val hash: String, val salt: String, val iterations: Int)

    fun hash(password: CharArray, iterations: Int = Pbkdf2.ITERATIONS): Hash {
        val salt = Pbkdf2.newSalt()
        val encoder = Base64.getEncoder()
        return Hash(encoder.encodeToString(Pbkdf2.derive(password, salt, iterations)), encoder.encodeToString(salt), iterations)
    }

    fun verify(password: CharArray, stored: Hash): Boolean {
        val decoder = Base64.getDecoder()
        val actual = Pbkdf2.derive(password, decoder.decode(stored.salt), stored.iterations)
        return MessageDigest.isEqual(actual, decoder.decode(stored.hash))
    }
}

class WrongPasswordException : Exception("Wrong password or damaged file")

/**
 * Password based AES-256-GCM. Layout: magic, iterations (4 bytes), salt, IV, ciphertext with tag.
 * The header is authenticated too, so any change to the file is detected.
 */
object BackupCipher {
    private val MAGIC = "TLBACKUP1".toByteArray(Charsets.US_ASCII)
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val HEADER_BYTES = MAGIC.size + 4 + Pbkdf2.SALT_BYTES + IV_BYTES
    private val ACCEPTED_ITERATIONS = 1..5_000_000

    fun isEncrypted(data: ByteArray): Boolean = data.size >= MAGIC.size && data.copyOf(MAGIC.size).contentEquals(MAGIC)

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = Pbkdf2.ITERATIONS): ByteArray {
        val salt = Pbkdf2.newSalt()
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val header = MAGIC + iterations.toBytes() + salt + iv
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iterations, iv, header)
        return header + cipher.doFinal(plain)
    }

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        if (!isEncrypted(data) || data.size <= HEADER_BYTES) throw WrongPasswordException()
        val header = data.copyOf(HEADER_BYTES)
        var at = MAGIC.size
        val iterations = header.copyOfRange(at, at + 4).fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 0xFF) }
        at += 4
        val salt = header.copyOfRange(at, at + Pbkdf2.SALT_BYTES)
        at += Pbkdf2.SALT_BYTES
        val iv = header.copyOfRange(at, at + IV_BYTES)
        // A hostile file could otherwise ask for billions of rounds and freeze the app.
        if (iterations !in ACCEPTED_ITERATIONS) throw WrongPasswordException()
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, iterations, iv, header).doFinal(data, HEADER_BYTES, data.size - HEADER_BYTES)
        } catch (_: GeneralSecurityException) {
            throw WrongPasswordException()
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iterations: Int, iv: ByteArray, header: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(Pbkdf2.derive(password, salt, iterations), "AES"), GCMParameterSpec(TAG_BITS, iv))
            updateAAD(header)
        }

    private fun Int.toBytes() = byteArrayOf((this ushr 24).toByte(), (this ushr 16).toByte(), (this ushr 8).toByte(), toByte())
}
