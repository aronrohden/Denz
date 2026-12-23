package dk.rohden.denz.testing

import java.io.Closeable
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Records every outgoing HTTP connection of the JVM: OkHttp and HttpURLConnection both ask the default ProxySelector
 * first. Install it before the client under test is built, because OkHttp keeps the selector it was built with.
 */
internal class RecordedRequests : Closeable {
    val uris = CopyOnWriteArrayList<URI>()
    private val previous: ProxySelector? = ProxySelector.getDefault()

    init {
        ProxySelector.setDefault(
            object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> {
                    uris += uri
                    return listOf(Proxy.NO_PROXY)
                }

                override fun connectFailed(
                    uri: URI,
                    address: SocketAddress,
                    failure: IOException,
                ) = Unit
            },
        )
    }

    override fun close() = ProxySelector.setDefault(previous)
}
