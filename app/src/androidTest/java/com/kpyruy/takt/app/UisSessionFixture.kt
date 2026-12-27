package com.kpyruy.takt.app

import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.data.uis.UisSession
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

internal class UisSessionFixture : AutoCloseable {
    private val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
    private val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    private val sessions = mutableSetOf<UisSession>()
    val server = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
    }

    @Suppress("UNCHECKED_CAST")
    fun connect(session: UisSession, study: Pair<String, String>? = null) {
        val client = createClient(study, authenticated = true)
        session.disconnect()
        session.javaClass.getDeclaredField("client").apply { isAccessible = true }.set(session, client)
        (session.javaClass.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(session) as MutableStateFlow<UisResult>).value = UisResult.CONNECTED
        sessions += session
    }

    fun useServerForNewClients(session: UisSession) {
        session.javaClass.getDeclaredField("newClient").apply { isAccessible = true }
            .set(session, { createClient(study = null, authenticated = false) })
        sessions += session
    }

    private fun createClient(study: Pair<String, String>?, authenticated: Boolean): Any {
        val origin = server.url("/")
        val clientType = Class.forName("com.kpyruy.takt.core.data.uis.UisClient")
        val client = clientType.getDeclaredConstructor(HttpUrl::class.java).newInstance(origin)
        val transportField = clientType.getDeclaredField("http").apply { isAccessible = true }
        val transport = transportField.get(client) as OkHttpClient
        if (authenticated) transport.cookieJar.saveFromResponse(origin, listOf(Cookie.Builder().name("UISAuth")
            .value("fixture").domain(origin.host).path("/").build()))
        transportField.set(client, transport.newBuilder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build())
        if (study != null) {
            clientType.getDeclaredField("primaryStudyContext").apply { isAccessible = true }.set(client, study)
        }
        return client
    }

    override fun close() {
        sessions.forEach(UisSession::disconnect)
        server.shutdown()
    }
}
