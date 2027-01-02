package com.ruhxmind.app.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class LocalVaultCryptoTest {
    private val alias = "thieftether_test_vault"
    private lateinit var vault: LocalVaultCrypto

    @Before
    fun setUp() {
        vault = LocalVaultCrypto(alias)
    }

    @After
    fun tearDown() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keyStore.deleteEntry(alias)
    }

    @Test
    fun encryptDecryptRoundTripPreservesPlaintext() {
        val plaintext = "private security event".toByteArray()
        val aad = "event:local-test:v1".toByteArray()

        val encrypted = vault.encrypt(plaintext, aad)
        assertNotEquals(String(encrypted.ciphertext.toByteArray()), String(plaintext))
        assertArrayEquals(plaintext, vault.decrypt(encrypted, aad))
    }

    @Test
    fun encryptionUsesDifferentNonceForEachPayload() {
        val first = vault.encrypt("same".toByteArray(), "record:1".toByteArray())
        val second = vault.encrypt("same".toByteArray(), "record:1".toByteArray())

        assertNotEquals(first.nonce, second.nonce)
        assertNotEquals(first.ciphertext, second.ciphertext)
    }

    @Test
    fun wrongAssociatedDataIsRejected() {
        val encrypted = vault.encrypt("sensitive".toByteArray(), "record:one".toByteArray())

        assertThrows(Exception::class.java) {
            vault.decrypt(encrypted, "record:two".toByteArray())
        }
    }

    @Test
    fun modifiedCiphertextIsRejected() {
        val encrypted = vault.encrypt("sensitive".toByteArray(), "record:one".toByteArray())
        val bytes = android.util.Base64.decode(encrypted.ciphertext, android.util.Base64.NO_WRAP)
        bytes[0] = (bytes[0].toInt() xor 0x01).toByte()
        val modified = encrypted.copy(
            ciphertext = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        )

        assertThrows(Exception::class.java) {
            vault.decrypt(modified, "record:one".toByteArray())
        }
    }

    @Test
    fun envelopeSerializationRoundTripPreservesFields() {
        val encrypted = vault.encrypt("payload".toByteArray(), "context".toByteArray())

        val parsed = LocalVaultCrypto.Envelope.fromJson(encrypted.toJson())

        assertArrayEquals("payload".toByteArray(), vault.decrypt(parsed, "context".toByteArray()))
    }

    @Test
    fun unsupportedEnvelopeVersionIsRejected() {
        val encrypted = vault.encrypt("payload".toByteArray(), "context".toByteArray())

        assertThrows(IllegalArgumentException::class.java) {
            vault.decrypt(encrypted.copy(version = 99), "context".toByteArray())
        }
    }
}
