package com.eli.toddlertv

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

// This phone's certificate, which the TV remembers after pairing. The private key never leaves
// Android's key store. The TV keeps one pairing per certificate name, so each phone needs a name of
// its own: before app 2.4.0 every phone was "Toddler Remote", and pairing one made the TV forget
// the others.
internal object TvIdentity {
    private const val SHARED_NAME = "CN=Toddler Remote"
    private const val ALIAS = "tv-remote"
    private const val STORE = "AndroidKeyStore"

    private val keys: KeyStore by lazy {
        KeyStore.getInstance(STORE).apply {
            load(null)
            if (!containsAlias(ALIAS)) create()
        }
    }

    val certificate: Certificate get() = keys.getCertificate(ALIAS)

    /** True for a certificate from before 2.4.0, named like every other phone's. */
    val hasSharedName: Boolean
        get() = (certificate as? X509Certificate)?.subjectX500Principal?.name == SHARED_NAME

    /** A new key with a name of its own. The TV no longer knows this phone until it pairs again. */
    @Synchronized
    fun renew() {
        keys.deleteEntry(ALIAS)
        create()
        cachedContext = null
    }

    private var cachedContext: SSLContext? = null

    val context: SSLContext
        @Synchronized get() = cachedContext ?: newContext().also { cachedContext = it }

    private fun newContext(): SSLContext {
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        managers.init(keys, null)
        // TVs sign their own certificates, so there is nothing to check them against here.
        // TvBridge checks that the TV is the same one that was paired.
        val anyTv = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {}
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, arrayOf(anyTv), null) }
    }

    private fun create() {
        // TLS needs to sign in several ways, so allow each of them.
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(2048)
            .setCertificateSubject(X500Principal("CN=${uniqueName()}"))
            .setDigests(
                KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512
            )
            .setSignaturePaddings(
                KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS
            )
            .setEncryptionPaddings(
                KeyProperties.ENCRYPTION_PADDING_NONE, KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1
            )
            .setRandomizedEncryptionRequired(false)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, STORE).apply {
            initialize(spec)
            generateKeyPair()
        }
    }

    // Shown nowhere, but it must differ between phones: the model and a few random letters.
    private fun uniqueName(): String {
        val model = Build.MODEL.orEmpty().filter { it.isLetterOrDigit() || it == ' ' || it == '-' }.take(30).trim()
        val suffix = ByteArray(3).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return listOf("Toddler Remote", model, suffix).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
