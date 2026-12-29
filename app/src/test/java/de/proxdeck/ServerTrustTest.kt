package de.proxdeck

import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.Rule
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.*

class ServerTrustTest {
    @get:Rule val folder = TemporaryFolder()

    // Real loopback TLS and distinct keys. Only the PVE responses are simulated.
    private class Node(val server: SSLServerSocket, val leaf: X509Certificate, val received: AtomicInteger) {
        val url = origin("127.0.0.1:" + server.localPort)
        fun client(pin: String?) = Api(url,"test@pve",fingerprint=pin)
    }

    private fun start(name: String, port: Int = 0, san: String = "ip:127.0.0.1"): Node {
        val file = File(folder.root,"$name.p12")
        val keytool = File(System.getProperty("java.home"),"bin/keytool")
        val password = "test-only"
        val generate = ProcessBuilder(keytool.path,"-genkeypair","-alias",name,"-storetype","PKCS12",
            "-keystore",file.path,"-storepass",password,"-keyalg","EC","-groupname","secp256r1",
            "-dname","CN=$name","-ext","SAN=$san","-validity","1").redirectErrorStream(true).start()
        val out = generate.inputStream.bufferedReader().readText()
        check(generate.waitFor()==0) {out}
        val keys = KeyStore.getInstance("PKCS12")
        file.inputStream().use { keys.load(it,password.toCharArray()) }
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        manager.init(keys,password.toCharArray())
        val context = SSLContext.getInstance("TLS")
        context.init(manager.keyManagers,null,null)
        val server = context.serverSocketFactory.createServerSocket() as SSLServerSocket
        server.reuseAddress = true
        server.bind(InetSocketAddress("127.0.0.1",port))
        val count = AtomicInteger()
        thread(isDaemon=true) {
            while(!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout=5000
                        val input=socket.getInputStream().bufferedReader()
                        val line=input.readLine() ?: return@use
                        count.incrementAndGet()
                        var length=0
                        while(true) {
                            val header=input.readLine() ?: return@use
                            if(header.isEmpty()) break
                            if(header.startsWith("Content-Length:",true)) length=header.substringAfter(":").trim().toInt()
                        }
                        repeat(length) { input.read() }
                        val body=when(line.split(" ")[1]) {
                            "/api2/json/access/ticket" -> """{"data":{"ticket":"PVE:mock","CSRFPreventionToken":"test"}}"""
                            "/api2/json/cluster/status" -> """{"data":[{"type":"cluster","name":"lab","quorate":1},{"type":"node","name":"a"},{"type":"node","name":"b"},{"type":"node","name":"c"}]}"""
                            else -> """{"data":[]}"""
                        }
                        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nConnection: close\r\n"+
                            "Content-Length: ${body.length}\r\n\r\n$body").toByteArray())
                    }
                } catch (_: java.io.IOException) { /* rejected handshake or server shutdown */ }
            }
        }
        return Node(server,keys.getCertificate(name) as X509Certificate,count)
    }
    private fun rejected(node: Node, pin: String?): Throwable {
        val api = node.client(pin)
        return try {
            assertThrows(SSLException::class.java) {runBlocking {api.login("test-password")}}
        } finally {api.close()}
    }

    @Test fun threeNodesAndCertificateRotation() {
        val nodes = mutableListOf<Node>()
        try {
            for(name in listOf("a","b","c")) nodes.add(start(name))
            val pins = mutableMapOf<String,String>()
            for(node in nodes) {
                val cert = requireNotNull(rejected(node,null).review())
                assertEquals(node.url,cert.server)
                assertEquals(node.leaf.sha256(),cert.leaf.sha256())
                assertNull(cert.previous)
                assertEquals(0,node.received.get())
                pins[node.url.toString()] = cert.leaf.sha256()
                val api = node.client(pins[node.url.toString()])
                try {
                    runBlocking {
                        api.login("test-password")
                        val status = api.request("/cluster/status").rows()
                        assertEquals(3,status.count { it.kind=="node" })
                    }
                    assertEquals(2,node.received.get())
                } finally {api.close()}
            }
            assertEquals(3,pins.values.toSet().size)
            val first = nodes.removeAt(0)
            first.server.close()
            val changed = start("new",first.url.port)
            nodes.add(changed)
            val old = pins.getValue(changed.url.toString())
            val alert = requireNotNull(rejected(changed,old).review())
            assertEquals(old,alert.previous)
            assertNotEquals(old,alert.leaf.sha256())
            assertEquals(0,changed.received.get())
        } finally {nodes.forEach {it.server.close()}}
    }
    @Test fun wrongNameStillFailsWithMatchingFingerprint() {
        val node = start("wrong",san="dns:elsewhere.invalid")
        try {
            assertTrue(rejected(node,node.leaf.sha256()) is SSLPeerUnverifiedException)
            assertEquals(0,node.received.get())
        } finally {node.server.close()}
    }
}
