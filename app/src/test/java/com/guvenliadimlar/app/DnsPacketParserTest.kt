package com.guvenliadimlar.app

import com.guvenliadimlar.app.service.DnsPacketParser
import com.guvenliadimlar.app.service.WebFilterCatalog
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
        out.write(0x01); out.write(0x00)
        out.write(0x00); out.write(0x01)
        repeat(6) { out.write(0x00) }
        for (label in domain.split(".")) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x01)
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
        assertEquals("m.tiktok.com", DnsPacketParser.extractQueryDomain(parsed!!.dnsPayload))
    }

    @Test
    fun subdomainAndCategoryMatchingWorkTogether() {
        val combined = WebFilterCatalog.domainsForCategories(
            setOf(WebFilterCatalog.CAT_SOCIAL_MEDIA, WebFilterCatalog.CAT_GAMING)
        ) + "customblock.org"

        assertTrue(DnsPacketParser.matchesBlockedDomain("m.tiktok.com", combined))
        assertTrue(DnsPacketParser.matchesBlockedDomain("www.roblox.com", combined))
        assertTrue(DnsPacketParser.matchesBlockedDomain("sub.customblock.org", combined))
        assertFalse(DnsPacketParser.matchesBlockedDomain("notiktok.com", combined))
        assertFalse(DnsPacketParser.matchesBlockedDomain("youtube.com", combined))
    }

    @Test
    fun buildNxDomainResponseSetsCorrectHeaderAndChecksum() {
        val query = buildDnsQuery("tiktok.com", 0x4242)
        val resp = DnsPacketParser.buildNxDomainResponse(query)
        assertEquals(0x81, resp[2].toInt() and 0xFF)
        assertEquals(0x83, resp[3].toInt() and 0xFF)
        val wrapped = DnsPacketParser.wrapIpv4UdpPacket(
            srcIp = byteArrayOf(10, 111.toByte(), 111.toByte(), 2),
            dstIp = byteArrayOf(10, 111.toByte(), 111.toByte(), 1),
            srcPort = 53,
            dstPort = 51000,
            udpPayload = resp
        )
        assertEquals(0, DnsPacketParser.computeIpChecksum(wrapped, 0, 20))
    }
}
