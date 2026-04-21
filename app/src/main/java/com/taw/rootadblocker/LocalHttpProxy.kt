package com.taw.rootadblocker

import android.util.Log
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.net.URL

class LocalHttpProxy(private val port: Int) : Runnable {
    private var serverSocket: ServerSocket? = null
    private var isRunning = false

    fun start() {
        isRunning = true
        Thread(this, "LocalHttpProxy").start()
    }

    fun stop() {
        isRunning = false
        serverSocket?.close()
    }

    override fun run() {
        try {
            serverSocket = ServerSocket(port)
            while (isRunning) {
                val clientSocket = serverSocket?.accept() ?: break
                Thread { handleClient(clientSocket) }.start()
            }
        } catch (e: Exception) {
            Log.e("Proxy", "Proxy Server error", e)
        }
    }

    private fun handleClient(clientSocket: Socket) {
        try {
            val input = clientSocket.getInputStream()
            val output = clientSocket.getOutputStream()
            val reader = BufferedReader(InputStreamReader(input))
            
            val firstLine = reader.readLine() ?: return
            val parts = firstLine.split(" ")
            if (parts.size < 2) return
            
            val method = parts[0]
            val requestUrl = parts[1]
            
            if (method == "CONNECT") {
                // HTTPS Tunneling
                handleHttps(requestUrl, clientSocket, output)
            } else {
                // HTTP
                handleHttp(method, requestUrl, reader, clientSocket, output)
            }
        } catch (e: Exception) {
            // Socket closed or error
        } finally {
            try { clientSocket.close() } catch (e: Exception) {}
        }
    }

    private fun handleHttp(method: String, url: String, reader: BufferedReader, clientSocket: Socket, output: OutputStream) {
        val isBlocked = BlocklistRepository.isUrlBlocked(url)
        BlocklistRepository.addLog(url, isBlocked, "HTTP")
        
        if (isBlocked) {
            output.write("HTTP/1.1 403 Forbidden\r\n\r\nBlocked by AdBlocker".toByteArray())
            return
        }

        // Forward HTTP (Minimal implementation: forward headers and body)
        try {
            val parsedUrl = URL(url)
            val serverSocket = Socket(parsedUrl.host, if (parsedUrl.port != -1) parsedUrl.port else 80)
            val serverOutput = serverSocket.getOutputStream()
            val serverInput = serverSocket.getInputStream()
            
            // Send original request
            serverOutput.write("$method ${parsedUrl.path} HTTP/1.1\r\n".toByteArray())
            var line: String?
            while (reader.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                serverOutput.write("$line\r\n".toByteArray())
            }
            serverOutput.write("\r\n".toByteArray())
            serverOutput.flush()
            
            // Forward response
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (serverInput.read(buffer).also { bytesRead = it } != -1) {
                output.write(buffer, 0, bytesRead)
            }
            serverSocket.close()
        } catch (e: Exception) {
            Log.e("Proxy", "HTTP Forwarding error", e)
        }
    }

    private fun handleHttps(hostPort: String, clientSocket: Socket, output: OutputStream) {
        val host = hostPort.split(":")[0]
        val isBlocked = BlocklistRepository.isUrlBlocked(host)
        BlocklistRepository.addLog(host, isBlocked, "HTTPS")
        
        if (isBlocked) {
            // Closing the socket is the simplest way to block HTTPS without a certificate
            clientSocket.close()
            return
        }

        try {
            output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
            output.flush()
            
            val parts = hostPort.split(":")
            val serverHost = parts[0]
            val serverPort = if (parts.size > 1) parts[1].toInt() else 443
            
            val remoteSocket = Socket(serverHost, serverPort)
            
            // Bidirectional streaming
            val clientInput = clientSocket.getInputStream()
            val remoteInput = remoteSocket.getInputStream()
            val remoteOutput = remoteSocket.getOutputStream()
            
            val thread1 = Thread { stream(clientInput, remoteOutput) }
            val thread2 = Thread { stream(remoteInput, output) }
            thread1.start()
            thread2.start()
            thread1.join()
            thread2.join()
            remoteSocket.close()
        } catch (e: Exception) {
            // Socket error
        }
    }

    private fun stream(input: InputStream, output: OutputStream) {
        try {
            val buffer = ByteArray(16384)
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                output.write(buffer, 0, bytesRead)
                output.flush()
            }
        } catch (e: Exception) {}
    }
}
