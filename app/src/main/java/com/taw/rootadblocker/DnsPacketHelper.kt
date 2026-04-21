package com.taw.rootadblocker

import java.nio.ByteBuffer

object DnsPacketHelper {

    fun extractDomain(dnsPayload: ByteArray): String? {
        try {
            val buffer = ByteBuffer.wrap(dnsPayload)
            buffer.position(12) // Skip DNS Header (12 bytes)
            
            val domain = StringBuilder()
            var length = buffer.get().toInt() and 0xFF
            while (length > 0) {
                for (i in 0 until length) {
                    domain.append(buffer.get().toInt().toChar())
                }
                length = buffer.get().toInt() and 0xFF
                if (length > 0) domain.append(".")
            }
            return domain.toString()
        } catch (e: Exception) {
            return null
        }
    }

    fun buildDnsResponse(queryPacket: ByteArray, blocked: Boolean): ByteArray {
        val buffer = ByteBuffer.wrap(queryPacket)
        val ipHeaderLen = (buffer.get(0).toInt() and 0x0F) * 4
        val udpHeaderPos = ipHeaderLen
        val dnsHeaderPos = udpHeaderPos + 8
        
        val dnsPayload = queryPacket.copyOfRange(dnsHeaderPos, queryPacket.size)
        val responseDnsPayload = if (blocked) {
            forgeBlockedDnsResponse(dnsPayload)
        } else {
            // This case shouldn't be reached if we forward allowed queries
            dnsPayload
        }

        // Build UDP Header
        val udpLen = 8 + responseDnsPayload.size
        val udpHeader = ByteBuffer.allocate(8)
        udpHeader.putShort(buffer.getShort(udpHeaderPos + 2)) // Source port = Query Dest Port
        udpHeader.putShort(buffer.getShort(udpHeaderPos))     // Dest port = Query Source Port
        udpHeader.putShort(udpLen.toShort())
        udpHeader.putShort(0) // Checksum (optional for IPv4)

        // Build IP Header
        val ipLen = ipHeaderLen + udpLen
        val ipHeader = ByteBuffer.allocate(ipHeaderLen)
        ipHeader.put(0, (0x45).toByte()) // IPv4, Header Len 20
        ipHeader.putShort(2, ipLen.toShort())
        ipHeader.put(9, 17) // Protocol UDP
        val srcIp = IntArray(4) { i -> queryPacket[ipHeaderLen - 8 + i].toInt() and 0xFF }
        val dstIp = IntArray(4) { i -> queryPacket[ipHeaderLen - 4 + i].toInt() and 0xFF }
        
        // Swap IPs
        for (i in 0..3) {
            ipHeader.put(12 + i, queryPacket[ipHeaderLen - 4 + i])
            ipHeader.put(16 + i, queryPacket[ipHeaderLen - 8 + i])
        }
        // Checksum would be needed here for real IP stacks, but often Android handles it
        
        val fullPacket = ByteArray(ipLen)
        System.arraycopy(ipHeader.array(), 0, fullPacket, 0, ipHeaderLen)
        System.arraycopy(udpHeader.array(), 0, fullPacket, ipHeaderLen, 8)
        System.arraycopy(responseDnsPayload, 0, fullPacket, ipHeaderLen + 8, responseDnsPayload.size)
        
        return fullPacket
    }

    private fun forgeBlockedDnsResponse(dnsQuery: ByteArray): ByteArray {
        val query = ByteBuffer.wrap(dnsQuery)
        val id = query.getShort()
        
        val response = ByteBuffer.allocate(dnsQuery.size + 16)
        response.putShort(id)
        response.putShort((0x8183).toShort()) // Standard response, No such name (NXDOMAIN) or 0x8180 for success
        // For simplicity, let's return NXDOMAIN (0x8183)
        response.putShort(query.getShort(4)) // Questions
        response.putShort(0) // Answers
        response.putShort(0) // Authority
        response.putShort(0) // Additional
        
        // Copy question section
        query.position(12)
        while (true) {
            val len = query.get().toInt() and 0xFF
            response.put(len.toByte())
            if (len == 0) break
            for (i in 0 until len) response.put(query.get())
        }
        response.putShort(query.getShort()) // Type
        response.putShort(query.getShort()) // Class
        
        val result = ByteArray(response.position())
        System.arraycopy(response.array(), 0, result, 0, response.position())
        return result
    }
}
