package com.eli.toddlertv

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.Certificate
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

// This phone's certificate, which the TV remembers after pairing. The private key never leaves
// Android's key store.
internal object TvIdentity {
    private const val ALIAS = "tv-remote"
    private const val STORE = "AndroidKeyStore"

    private val keys: KeyStore by lazy {
        KeyStore.getInstance(STORE).apply {
            load(null)
            if (!containsAlias(ALIAS)) create()
        }
    }

    val certificate: Certificate get() = keys.getCertificate(ALIAS)

    val context: SSLContext by lazy {
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        managers.init(keys, null)
        // TVs sign their own certificates, so there is nothing to check them against here.
        // TvBridge checks that the TV is the same one that was paired.
        val anyTv = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {}
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        SSLContext.getInstance("TLS").apply { init(managers.keyManagers, arrayOf(anyTv), null) }
    }

    private fun create() {
        // TLS needs to sign in several ways, so allow each of them.
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(2048)
            .setCertificateSubject(X500Principal("CN=Toddler Remote"))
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
}
