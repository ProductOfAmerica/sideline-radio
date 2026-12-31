package app.sideline.radio.data

import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress

/** Runs [block] with a server that answers over HTTPS, its address, and a client that trusts its certificate. */
internal inline fun withHttpsServer(block: (server: MockWebServer, address: HttpUrl, client: OkHttpClient) -> Unit) {
    val certificate = HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
    val trusted = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    val client = OkHttpClient.Builder().sslSocketFactory(trusted.sslSocketFactory(), trusted.trustManager).build()
    MockWebServer().use { server ->
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port = 0)
        block(server, "https://127.0.0.1:${server.port}/".toHttpUrl(), client)
    }
}
