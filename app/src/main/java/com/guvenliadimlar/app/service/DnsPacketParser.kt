package com.guvenliadimlar.app.service

import java.io.ByteArrayOutputStream

data class Ipv4UdpDnsPacket(
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dnsPayload: ByteArray
)

/**
 * Pure Kotlin IPv4 / UDP / DNS packet parser & builder for local VPN domain filtering.
 */
object DnsPacketParser {

    private val NOISE_SUFFIXES = listOf(
        ".arpa",
        ".local",
        "connectivitycheck.gstatic.com",
        "clients3.google.com",
        "googleapis.com",
        "gstatic.com",
        "gvt1.com",
        "gvt2.com",
        "ntfy.sh",
        "cloudflare-dns.com",
        "android.com",
        "mtalk.google.com"
    )

    fun extractIpv4UdpDns(packet: ByteArray, length: Int): Ipv4UdpDnsPacket? {
        if (length < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // UDP

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)

        val srcPort = readUInt16(packet, ihl)
        val dstPort = readUInt16(packet, ihl + 2)
        if (dstPort != 53) return null

        val udpLength = readUInt16(packet, ihl + 4)
        if (udpLength < 8 || ihl + udpLength > length) return null
        val dnsOffset = ihl + 8
        val dnsLength = udpLength - 8
        if (dnsLength < 12) return null

        val dnsPayload = packet.copyOfRange(dnsOffset, dnsOffset + dnsLength)
        return Ipv4UdpDnsPacket(srcIp, dstIp, srcPort, dstPort, dnsPayload)
    }

    fun extractQueryDomain(dnsPayload: ByteArray, offset: Int = 0, length: Int = dnsPayload.size): String? {
        if (length < 12 || offset + length > dnsPayload.size) return null
        val qdCount = readUInt16(dnsPayload, offset + 4)
        if (qdCount < 1) return null

        var pos = offset + 12
        val end = offset + length
        val labels = mutableListOf<String>()
        var steps = 0
        while (pos < end && steps++ < 64) {
            val len = dnsPayload[pos].toInt() and 0xFF
            if (len == 0) break
            // Reject DNS compression pointers inside QNAME of a fresh query
            if ((len and 0xC0) != 0) return null
            pos++
            if (pos + len > end) return null
            val label = String(dnsPayload, pos, len, Charsets.US_ASCII)
            labels.add(label)
            pos += len
        }
        if (labels.isEmpty()) return null
        return labels.joinToString(".").lowercase()
    }

    fun matchesBlockedDomain(domain: String, blockedList: Collection<String>): Boolean {
        val cleanDomain = domain.trim().trimEnd('.').lowercase()
        if (cleanDomain.isEmpty()) return false
        for (raw in blockedList) {
            val blocked = raw.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .trimEnd('.')
                .lowercase()
            if (blocked.isEmpty()) continue
            if (cleanDomain == blocked || cleanDomain.endsWith(".$blocked")) {
                return true
            }
        }
        return false
    }

    fun isNoiseDomain(domain: String): Boolean {
        val d = domain.lowercase()
        return NOISE_SUFFIXES.any { d == it || d.endsWith(it) || d.endsWith(".$it") }
    }

    fun buildNxDomainResponse(dnsQuery: ByteArray): ByteArray {
        if (dnsQuery.size < 12) return ByteArray(0)
        // Find end of first question section
        var pos = 12
        while (pos < dnsQuery.size) {
            val len = dnsQuery[pos].toInt() and 0xFF
            if (len == 0) {
                pos++
                break
            }
            if ((len and 0xC0) != 0) {
                pos += 2
                break
            }
            pos += 1 + len
        }
        val questionEnd = (pos + 4).coerceAtMost(dnsQuery.size)

        val out = ByteArrayOutputStream(questionEnd)
        // Transaction ID
        out.write(dnsQuery[0].toInt())
        out.write(dnsQuery[1].toInt())
        // Flags: QR=1, Opcode=0, AA=0, TC=0, RD=1 -> 0x81; RA=1, Z=0, RCODE=3 (NXDOMAIN) -> 0x83
        out.write(0x81)
        out.write(0x83)
        // QDCOUNT = 1
        out.write(0x00)
        out.write(0x01)
        // ANCOUNT = 0, NSCOUNT = 0, ARCOUNT = 0
        repeat(6) { out.write(0x00) }
        // Copy Question
        if (questionEnd > 12) {
            out.write(dnsQuery, 12, questionEnd - 12)
        }
        return out.toByteArray()
    }

    fun wrapIpv4UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        udpPayload: ByteArray
    ): ByteArray {
        require(srcIp.size == 4 && dstIp.size == 4) { "IPv4 addresses must be 4 bytes" }
        val udpLength = 8 + udpPayload.size
        val totalLength = 20 + udpLength
        val packet = ByteArray(totalLength)

        // IPv4 Header (20 bytes)
        packet[0] = 0x45.toByte() // Version 4, IHL 5
        packet[1] = 0x00.toByte() // DSCP/ECN
        writeUInt16(packet, 2, totalLength)
        writeUInt16(packet, 4, 0) // Identification
        writeUInt16(packet, 6, 0) // Flags / Fragment offset
        packet[8] = 64.toByte()   // TTL
        packet[9] = 17.toByte()   // Protocol UDP
        writeUInt16(packet, 10, 0) // Checksum placeholder
        System.arraycopy(srcIp, 0, packet, 12, 4)
        System.arraycopy(dstIp, 0, packet, 16, 4)
        val ipChecksum = computeIpChecksum(packet, 0, 20)
        writeUInt16(packet, 10, ipChecksum)

        // UDP Header (8 bytes)
        writeUInt16(packet, 20, srcPort)
        writeUInt16(packet, 22, dstPort)
        writeUInt16(packet, 24, udpLength)
        writeUInt16(packet, 26, 0) // Checksum placeholder
        System.arraycopy(udpPayload, 0, packet, 28, udpPayload.size)

        val udpChecksum = computeUdpChecksum(srcIp, dstIp, packet, 20, udpLength)
        writeUInt16(packet, 26, if (udpChecksum == 0) 0xFFFF else udpChecksum)

        return packet
    }

    fun computeIpChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return sum.inv().toInt() and 0xFFFF
    }

    private fun computeUdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        udpSegment: ByteArray,
        offset: Int,
        udpLength: Int
    ): Int {
        var sum = 0L
        // Pseudo header
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += 17L // Protocol UDP
        sum += udpLength.toLong()

        var i = offset
        val end = offset + udpLength
        while (i + 1 < end) {
            sum += ((udpSegment[i].toInt() and 0xFF) shl 8) or (udpSegment[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (udpSegment[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return sum.inv().toInt() and 0xFFFF
    }

    private fun readUInt16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun writeUInt16(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }
}
