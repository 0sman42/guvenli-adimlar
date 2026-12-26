package com.guvenliadimlar.app

import com.guvenliadimlar.app.service.DnsPacketParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsPacketParserTest {

    private fun buildDnsQuery(domain: String, txId: Int = 0x1234): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((txId ushr 8) and 0xFF)
        out.write(txId and 0xFF)
        // Flags: RD = 1
        out.write(0x01); out.write(0x00)
        // QDCOUNT = 1
        out.write(0x00); out.write(0x01)
        // ANCOUNT, NSCOUNT, ARCOUNT = 0
        repeat(6) { out.write(0x00) }
        for (label in domain.split(".")) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00) // Root label terminator
        out.write(0x00); out.write(0x01) // QTYPE = A
        out.write(0x00); out.write(0x01) // QCLASS = IN
        return out.toByteArray()
    }

    @Test
    fun extractsDomainFromIpv4UdpDnsPacket() {
        val dns = buildDnsQuery("m.TikTok.com", 0xABCD)
        val rawPkt = DnsPacketParser.wrapIpv4UdpPacket(
            srcIp = byteArrayOf(10, 111.toByte(), 111.toByte(), 1),
            dstIp = byteArrayOf(10, 111.toByte(), 111.toByte(), 2),
            srcPort = 54321,
            dstPort = 53,
            udpPayload = dns
        )

        val parsed = DnsPacketParser.extractIpv4UdpDns(rawPkt, rawPkt.size)
        assertNotNull(parsed)
        assertEquals(54321, parsed!!.srcPort)
        assertEquals(53, parsed.dstPort)
        val domain = DnsPacketParser.extractQueryDomain(parsed.dnsPayload)
        assertEquals("m.tiktok.com", domain)
    }

    @Test
    fun subdomainMatchingBlocksSubdomainsOnly() {
        val blocked = listOf("tiktok.com", "https://instagram.com/")
        assertTrue(DnsPacketParser.matchesBlockedDomain("tiktok.com", blocked))
        assertTrue(DnsPacketParser.matchesBlockedDomain("m.tiktok.com", blocked))
        assertTrue(DnsPacketParser.matchesBlockedDomain("www.instagram.com", blocked))
        assertFalse(DnsPacketParser.matchesBlockedDomain("notiktok.com", blocked))
        assertFalse(DnsPacketParser.matchesBlockedDomain("wikipedia.org", blocked))
    }

    @Test
    fun buildNxDomainResponseSetsCorrectHeaderAndChecksum() {
        val query = buildDnsQuery("tiktok.com", 0x4242)
        val resp = DnsPacketParser.buildNxDomainResponse(query)
        assertEquals(0x42, resp[0].toInt() and 0xFF)
        assertEquals(0x42, resp[1].toInt() and 0xFF)
        assertEquals(0x81, resp[2].toInt() and 0xFF) // QR=1, RD=1
        assertEquals(0x83, resp[3].toInt() and 0xFF) // RA=1, RCODE=3 (NXDOMAIN)
        assertEquals(query.size, resp.size)

        val wrapped = DnsPacketParser.wrapIpv4UdpPacket(
            srcIp = byteArrayOf(10, 111.toByte(), 111.toByte(), 2),
            dstIp = byteArrayOf(10, 111.toByte(), 111.toByte(), 1),
            srcPort = 53,
            dstPort = 51000,
            udpPayload = resp
        )
        // Verifying Internet checksum over full IPv4 header including checksum field yields 0
        assertEquals(0, DnsPacketParser.computeIpChecksum(wrapped, 0, 20))
    }
}
