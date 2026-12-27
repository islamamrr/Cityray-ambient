package dev.carapps.fog

import android.net.http.X509TrustManagerExtensions
import android.util.Log
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Keeps secure connections working when the head unit's clock is some hours off, as it is when
 * its time zone is left on China and the clock is set by hand.
 *
 * Some servers, the map's among them, attach a note from their certificate's issuer that says
 * "still valid". It is only good from the moment it was signed, often a few hours ago, so on a
 * clock that is behind it seems to come from the future and Android refuses the connection.
 *
 * Android's own full check always runs first. Only when that note's dates are the one thing
 * wrong is the certificate checked again without the note, the way Android checks every server
 * that sends none: issuer, signatures, dates and host name must all still be right.
 */
object WebTrust {
    private const val TAG = "WebTrust"
    private var installed = false

    /** True once a connection only worked because of the second check, so the clock is probably wrong. */
    @Volatile var noteIgnored = false
        private set

    /** Covers every HttpsURLConnection in the app, which is all of them. */
    @Synchronized
    fun install() {
        if (installed) return
        installed = true
        try {
            val f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            f.init(null as KeyStore?)
            val system = f.trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf<TrustManager>(ClockTolerant(system)), null)
            HttpsURLConnection.setDefaultSSLSocketFactory(ctx.socketFactory)
        } catch (e: Exception) {
            Log.w(TAG, "Using Android's own checks only", e)
        }
    }

    /** True when the only complaint is that the issuer's note is outside its dates. */
    internal fun isNoteOutOfDate(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.take(6)
            .any { it is CertPathValidatorException && it.message.orEmpty().startsWith("Response is unreliable: its validity interval") }

    private class ClockTolerant(private val system: X509ExtendedTrustManager) : X509ExtendedTrustManager() {
        private val withoutNote = X509TrustManagerExtensions(system as X509TrustManager)

        private inline fun check(chain: Array<X509Certificate>, type: String, host: () -> String?, full: () -> Unit) {
            try {
                full()
            } catch (e: CertificateException) {
                if (!isNoteOutOfDate(e)) throw e
                withoutNote.checkServerTrusted(chain, type, host() ?: throw e)
                if (!noteIgnored) Log.i(TAG, "The issuer's note doesn't fit this clock; the certificate itself is good")
                noteIgnored = true
            }
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, type: String, socket: Socket) =
            check(chain, type, { (socket as? SSLSocket)?.handshakeSession?.peerHost }) { system.checkServerTrusted(chain, type, socket) }

        override fun checkServerTrusted(chain: Array<X509Certificate>, type: String, engine: SSLEngine) =
            check(chain, type, { engine.handshakeSession?.peerHost }) { system.checkServerTrusted(chain, type, engine) }

        override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) = system.checkServerTrusted(chain, type)
        override fun checkClientTrusted(chain: Array<X509Certificate>, type: String, socket: Socket) = system.checkClientTrusted(chain, type, socket)
        override fun checkClientTrusted(chain: Array<X509Certificate>, type: String, engine: SSLEngine) = system.checkClientTrusted(chain, type, engine)
        override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = system.checkClientTrusted(chain, type)
        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }
}
