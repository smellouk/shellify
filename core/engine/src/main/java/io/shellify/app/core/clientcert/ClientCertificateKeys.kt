package io.shellify.app.core.clientcert

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.security.KeyChain
import android.security.KeyChainException
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.Principal

/** What the user is shown when a certificate has to be chosen. */
data class ClientCertificateQuestion(
    val site: ClientCertificateSite,
    val issuers: List<Principal>,
    val keyTypes: List<String>,
)

/** The certificates the user installed in Android. */
interface ClientCertificateKeys {
    /** Lets the user choose. [onChosen] may be called on any thread, with null for "none". */
    fun choose(activity: Activity, question: ClientCertificateQuestion, onChosen: (String?) -> Unit)

    /** Null when the certificate was removed or Shellify may no longer use it. */
    suspend fun load(alias: String): ClientCertificate?
}

/** Android's own chooser and key store. Choosing a certificate is what allows Shellify to use it. */
class KeyChainCertificateKeys(private val context: Context) : ClientCertificateKeys {

    override fun choose(activity: Activity, question: ClientCertificateQuestion, onChosen: (String?) -> Unit) {
        try {
            KeyChain.choosePrivateKeyAlias(
                activity,
                { alias -> onChosen(alias) },
                keyChainKeyTypes(question.keyTypes),
                question.issuers.toTypedArray().takeIf { it.isNotEmpty() },
                question.site.host,
                question.site.port ?: UNKNOWN_PORT,
                null,
            )
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "This device has no certificate chooser", e)
            onChosen(null)
        }
    }

    // Both calls wait for another process and must not run on the main thread.
    override suspend fun load(alias: String): ClientCertificate? = withContext(Dispatchers.IO) {
        try {
            val key = KeyChain.getPrivateKey(context, alias)
            val chain = KeyChain.getCertificateChain(context, alias)
            if (key == null || chain.isNullOrEmpty()) null else ClientCertificate(alias, key, chain.toList())
        } catch (e: KeyChainException) {
            unusable(e)
        } catch (e: IllegalStateException) {
            unusable(e)
        } catch (e: SecurityException) {
            unusable(e)
        }
    }

    private fun unusable(cause: Exception): ClientCertificate? {
        Log.w(TAG, "A chosen client certificate cannot be used: ${cause.javaClass.simpleName}")
        return null
    }

    private companion object {
        const val TAG = "ClientCertificateKeys"
        const val UNKNOWN_PORT = -1
    }
}

/** WebView says "ECDSA" where Android's chooser only knows "EC", and then it would offer no such certificate. */
internal fun keyChainKeyTypes(keyTypes: List<String>): Array<String>? = keyTypes
    .map { it.uppercase() }
    .mapNotNull { type ->
        when {
            type.startsWith("RSA") -> "RSA"
            type.startsWith("EC") -> "EC"
            else -> null
        }
    }
    .distinct()
    .toTypedArray()
    .takeIf { it.isNotEmpty() }
