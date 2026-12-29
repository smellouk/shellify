package io.shellify.app.util

import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.net.ServerSocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

/** Throwaway keys and self-signed certificates, made on the device so that none is kept in the repository. */
object TestTls {

    private const val KEY_STORE = "AndroidKeyStore"
    private const val PREFIX = "mtls_test_"
    private const val KEY_TYPE = "EC"

    class Identity(val privateKey: PrivateKey, val certificate: X509Certificate)

    fun createIdentity(name: String): Identity {
        val alias = PREFIX + name
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            // TLS hashes the message itself, so the key must also sign what is hashed already.
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384)
            .setCertificateSubject(X500Principal("CN=$name"))
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEY_STORE).apply { initialize(spec) }.generateKeyPair()
        val store = keyStore()
        return Identity(store.getKey(alias, null) as PrivateKey, store.getCertificate(alias) as X509Certificate)
    }

    fun deleteIdentities() {
        val store = keyStore()
        store.aliases().toList().filter { it.startsWith(PREFIX) }.forEach(store::deleteEntry)
    }

    /** Sockets of an HTTPS server that asks for a client certificate and also accepts "none". */
    fun askingServerSockets(server: Identity): ServerSocketFactory {
        val context = SSLContext.getInstance("TLS").apply { init(arrayOf(ServerKey(server)), arrayOf(AcceptAnyClient), null) }
        return object : ServerSocketFactory() {
            override fun createServerSocket(port: Int): ServerSocket = asking(context.serverSocketFactory.createServerSocket(port))
            override fun createServerSocket(port: Int, backlog: Int): ServerSocket =
                asking(context.serverSocketFactory.createServerSocket(port, backlog))
            override fun createServerSocket(port: Int, backlog: Int, address: InetAddress?): ServerSocket =
                asking(context.serverSocketFactory.createServerSocket(port, backlog, address))
        }
    }

    private fun asking(socket: ServerSocket) = socket.also { (it as SSLServerSocket).wantClientAuth = true }

    private fun keyStore() = KeyStore.getInstance(KEY_STORE).apply { load(null) }

    private class ServerKey(private val identity: Identity) : X509ExtendedKeyManager() {
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) =
            KEY_TYPE.takeIf { keyType == KEY_TYPE }
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(KEY_TYPE)
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?) = arrayOf(identity.certificate)
        override fun getPrivateKey(alias: String?) = identity.privateKey
    }

    /** The test looks at the certificate itself. */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object AcceptAnyClient : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
}
