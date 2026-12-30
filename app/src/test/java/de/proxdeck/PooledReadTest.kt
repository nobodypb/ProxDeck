package de.proxdeck

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.net.InetAddress
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class PooledReadTest {
    private class Endpoint(val partial:Boolean=false, val failAgain:Boolean=false):AutoCloseable {
        private val server=ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))
        val count=AtomicInteger()
        val accepted=AtomicInteger()
        val api=Api(origin("127.0.0.1:${server.localPort}"),"test@pve",OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            chain.proceed(request.newBuilder().url(request.url.newBuilder().scheme("http").build()).build())
        })
        init {
            thread(isDaemon=true) {
                try {
                    while(!server.isClosed) {
                        val peer=server.accept()
                        val connection=accepted.incrementAndGet()
                        thread(isDaemon=true) {
                            peer.use {
                                it.soTimeout=12000
                                val input=it.getInputStream().bufferedReader()
                                while(input.readLine()!=null) {
                                    while(!input.readLine().isNullOrEmpty()) {}
                                    val n=count.incrementAndGet()
                                    val body="""{"data":[]}"""
                                    if((n==2 && connection==1) || (connection>1 && failAgain)) {
                                        if(partial) it.getOutputStream().write(
                                            "HTTP/1.1 200 OK\r\nContent-Length: 11\r\n\r\n{".toByteArray())
                                        break
                                    }
                                    it.getOutputStream().write(
                                        ("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n"+body).toByteArray())
                                }
                            }
                        }
                    }
                } catch (_:IOException) {}
            }
        }
        override fun close() {api.close();server.close()}
    }

    @Test fun consoleTicketsAvoidIdlePool() = runBlocking {
        Endpoint().use {
            it.api.request("/cluster/status")
            it.api.request("/nodes/test/termproxy","POST")
            it.api.request("/nodes/test/termproxy","POST")
            assertEquals(3,it.count.get())
            assertEquals(3,it.accepted.get())
            assertFalse(it.api.writeClient.retryOnConnectionFailure)
        }
    }

    @Test fun retryOnReusedConnection() = runBlocking {
        Diagnostics.clear()
        Endpoint().use {
            it.api.request("/cluster/status")
            assertEquals(0,it.api.request("/cluster/resources").rows().size)
            assertEquals(3,it.count.get())
            assertEquals(2,it.accepted.get())
            val report=Diagnostics.report()
            assertTrue(report,report.contains("EOF WAIT pooled"))
            assertTrue(report,report.contains("try=2"))
            assertTrue(report,report.contains("retry=true"))
        }
    }

    @Test fun secondFailureIsFinal() = runBlocking {
        Endpoint(failAgain=true).use {
            it.api.request("/cluster/tasks")
            assertTrue(runCatching { it.api.request("/nodes/test/status") }.isFailure)
            assertEquals(3,it.count.get())
        }
    }

    @Test fun noRetryAfterHeadersOrOnWrites() = runBlocking {
        for(method in listOf("GET","POST","PUT","DELETE")) Endpoint(partial=method=="GET",failAgain=method!="GET").use {
            it.api.request("/cluster/tasks")
            assertTrue(runCatching { it.api.request("/nodes/test/status",method) }.isFailure)
            assertEquals(2,it.count.get())
        }
    }
}
