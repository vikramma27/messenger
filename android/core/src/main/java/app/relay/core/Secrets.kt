package app.relay.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keys that never leave the phone's security chip. Tests use a software version. */
interface Secrets {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
    /** Makes PIN guesses impossible away from this phone. */
    fun mac(data: ByteArray): ByteArray
    /** The public key this device signs in with (X.509). Creates the pair when needed. */
    fun authKey(): ByteArray
    fun sign(data: ByteArray): ByteArray
    fun newAuthKey()
    fun wipe()
}

class KeystoreSecrets : Secrets {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun wrapKey(): SecretKey = store.getKey(WRAP, null) as SecretKey? ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(WRAP, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        generateKey()
    }

    private fun macKey(): SecretKey = store.getKey(MAC, null) as SecretKey? ?: KeyGenerator.getInstance("HmacSHA256", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(MAC, KeyProperties.PURPOSE_SIGN).build())
        generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        return c.iv + c.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, sealed, 0, 12)) }
        return c.doFinal(sealed, 12, sealed.size - 12)
    }

    override fun mac(data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").apply { init(macKey()) }.doFinal(data)

    override fun authKey(): ByteArray {
        if (!store.containsAlias(AUTH)) newAuthKey()
        return store.getCertificate(AUTH).publicKey.encoded
    }

    override fun newAuthKey() {
        store.deleteEntry(AUTH)
        KeyPairGenerator.getInstance("EC", "AndroidKeyStore").run {
            initialize(KeyGenParameterSpec.Builder(AUTH, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests("SHA-256").build())
            generateKeyPair()
        }
    }

    override fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(store.getKey(AUTH, null) as PrivateKey)
        update(data)
        sign()
    }

    override fun wipe() = listOf(WRAP, MAC, AUTH).forEach(store::deleteEntry)

    private companion object { const val WRAP = "relay.wrap"; const val MAC = "relay.mac"; const val AUTH = "relay.auth" }
}
