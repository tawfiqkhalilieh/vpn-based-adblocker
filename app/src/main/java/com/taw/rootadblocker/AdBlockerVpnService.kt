package com.taw.rootadblocker

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer

class AdBlockerVpnService : VpnService(), Runnable {
    companion object {
        const val ACTION_STOP = "com.taw.rootadblocker.STOP"
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private var thread: Thread? = null
    private var proxy: LocalHttpProxy? = null
    @Volatile private var isRunning = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }

        if (thread == null) {
            isRunning = true
            proxy = LocalHttpProxy(8080)
            proxy?.start()
            thread = Thread(this, "AdBlockerVpnThread")
            thread?.start()
        }
        return START_STICKY
    }

    private fun stopVpn() {
        isRunning = false
        thread?.interrupt()
        proxy?.stop()
        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            Log.e("AdBlockerVpn", "Error closing VPN interface", e)
        }
        vpnInterface = null
        thread = null
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    override fun run() {
        try {
            setupVpn()
            if (vpnInterface == null) return

            val input = FileInputStream(vpnInterface?.fileDescriptor)
            val output = FileOutputStream(vpnInterface?.fileDescriptor)
            val buffer = ByteArray(32767)

            while (isRunning && !Thread.interrupted()) {
                try {
                    val length = input.read(buffer)
                    if (length > 0) {
                        handlePacket(buffer, length, output)
                    }
                } catch (e: Exception) {
                    if (isRunning) Log.e("AdBlockerVpn", "Error reading from VPN interface", e)
                    break
                }
            }
        } catch (e: Exception) {
            Log.e("AdBlockerVpn", "Error in VPN loop", e)
        } finally {
            isRunning = false
            try {
                vpnInterface?.close()
            } catch (e: Exception) {}
            vpnInterface = null
        }
    }

    private fun setupVpn() {
        val builder = Builder()
        builder.setMtu(1500)
        builder.addAddress("10.0.0.2", 32)
        builder.addDnsServer("10.0.0.1")
        builder.addRoute("10.0.0.1", 32) 
        builder.setHttpProxy(android.net.ProxyInfo.buildDirectProxy("localhost", 8080))
        builder.setSession("VibeShield")
        vpnInterface = builder.establish()
    }

    private fun handlePacket(packet: ByteArray, length: Int, output: FileOutputStream) {
        val buffer = ByteBuffer.wrap(packet, 0, length)
        val ipHeaderLen = (buffer.get().toInt() and 0x0F) * 4
        if (length < ipHeaderLen + 9) return
        
        buffer.position(9)
        val protocol = buffer.get().toInt() and 0xFF
        
        if (protocol == 17) { // UDP (For DNS)
            if (length < ipHeaderLen + 8) return
            buffer.position(ipHeaderLen)
            val dstPort = buffer.short.toInt() and 0xFFFF
            
            if (dstPort == 53) {
                val dnsHeaderPos = ipHeaderLen + 8
                val dnsPayload = packet.copyOfRange(dnsHeaderPos, length)
                val domain = DnsPacketHelper.extractDomain(dnsPayload)
                
                if (domain != null && BlocklistRepository.isUrlBlocked(domain)) {
                    Log.d("AdBlockerVpn", "Blocking domain (DNS): $domain")
                    BlocklistRepository.addLog(domain, true, "DNS")
                    val response = DnsPacketHelper.buildDnsResponse(packet.copyOfRange(0, length), true)
                    output.write(response)
                    return
                } else {
                    forwardDns(dnsPayload, packet.copyOfRange(0, length), output)
                    return
                }
            }
        }
    }

    private fun forwardDns(dnsPayload: ByteArray, originalPacket: ByteArray, output: FileOutputStream) {
        Thread {
            try {
                val socket = DatagramSocket()
                val serverAddress = InetAddress.getByName("8.8.8.8")
                val request = DatagramPacket(dnsPayload, dnsPayload.size, serverAddress, 53)
                socket.send(request)
                
                val responseBuffer = ByteArray(1024)
                val responsePacket = DatagramPacket(responseBuffer, responseBuffer.size)
                socket.receive(responsePacket)
                
                val responseData = responsePacket.data.copyOfRange(0, responsePacket.length)
                val fullResponse = buildFullResponse(originalPacket, responseData)
                output.write(fullResponse)
                socket.close()
            } catch (e: Exception) {
                if (isRunning) Log.e("AdBlockerVpn", "DNS Forwarding failed", e)
            }
        }.start()
    }

    private fun buildFullResponse(queryPacket: ByteArray, dnsResponse: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(queryPacket)
        val ipHeaderLen = (buffer.get(0).toInt() and 0x0F) * 4
        val udpLen = 8 + dnsResponse.size
        val ipLen = ipHeaderLen + udpLen
        
        val response = ByteBuffer.allocate(ipLen)
        response.put(queryPacket.copyOfRange(0, ipHeaderLen))
        response.putShort(2, ipLen.toShort())
        for (i in 0..3) {
            response.put(12 + i, queryPacket[ipHeaderLen - 4 + i])
            response.put(16 + i, queryPacket[ipHeaderLen - 8 + i])
        }
        response.putShort(buffer.getShort(ipHeaderLen + 2))
        response.putShort(buffer.getShort(ipHeaderLen))
        response.putShort(udpLen.toShort())
        response.putShort(0)
        response.put(dnsResponse)
        return response.array()
    }
}
