package com.hos.app.core.backup

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backups: AES-256-GCM with a key from PBKDF2-HMAC-SHA256.
 * File layout: MAGIC | salt (16) | iv (12) | ciphertext+tag. GCM also detects a wrong password or a damaged file.
 */
object BackupCrypto {
    private val MAGIC = "HOSENC1\n".toByteArray()
    private const val SALT = 16
    private const val IV = 12
    private const val ITERATIONS = 210_000

    class WrongPassword : Exception("Wrong password or damaged file")

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size > MAGIC.size && bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(SALT).also(rnd::nextBytes)
        val iv = ByteArray(IV).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + cipher.doFinal(plain)
    }

    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        require(isEncrypted(file)) { "Not an encrypted HOS backup" }
        var i = MAGIC.size
        val salt = file.copyOfRange(i, i + SALT).also { i += SALT }
        val iv = file.copyOfRange(i, i + IV).also { i += IV }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        return try { cipher.doFinal(file, i, file.size - i) } catch (e: AEADBadTagException) { throw WrongPassword() }
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
