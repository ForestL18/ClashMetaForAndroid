package com.github.kr328.clash.core

import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.util.encodePathSegment
import com.github.kr328.clash.core.util.encodeQueryParam
import com.github.kr328.clash.core.util.formatTraffic
import com.github.kr328.clash.core.util.parseRfc3339ToEpochMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalApiParserTest {
    @Test
    fun testRfc3339Parsing() {
        assertEquals(0L, parseRfc3339ToEpochMillis(""))
        assertEquals(0L, parseRfc3339ToEpochMillis("0001-01-01T00:00:00Z"))
        assertEquals(0L, parseRfc3339ToEpochMillis("not-a-timestamp"))
        assertEquals(0L, parseRfc3339ToEpochMillis("2024-02-29T12:34:56Zextra"))

        // 1970-01-01T00:00:00Z == 0ms
        assertEquals(0L, parseRfc3339ToEpochMillis("1970-01-01T00:00:00Z"))
        // Leap day 2024-02-29T00:00:00.123456Z
        assertEquals(1709164800123L, parseRfc3339ToEpochMillis("2024-02-29T00:00:00.123456Z"))
        // Offset +08:00 equals 00:00:00Z
        assertEquals(1709164800500L, parseRfc3339ToEpochMillis("2024-02-29T08:00:00.5+08:00"))
        // Negative offset -05:30
        assertEquals(1709184600000L, parseRfc3339ToEpochMillis("2024-02-29T00:00:00-05:30"))
    }

    @Test
    fun testUrlEncoding() {
        assertEquals("HK%2FNode%2001", encodePathSegment("HK/Node 01"))
        assertEquals("100%25%20Fast", encodePathSegment("100% Fast"))
        assertEquals("Group%20%231", encodePathSegment("Group #1"))
        assertEquals(
            "https%3A%2F%2Fwww.gstatic.com%2Fgenerate_204",
            encodeQueryParam("https://www.gstatic.com/generate_204")
        )
        assertEquals("a-b_c.d~1", encodePathSegment("a-b_c.d~1"))
    }

    @Test
    fun testFormatTraffic() {
        assertEquals("0 Bytes", (-5L).formatTraffic())
        assertEquals("512 Bytes", 512L.formatTraffic())
        assertEquals("1.00 KiB", 1024L.formatTraffic())
        assertEquals("1.50 MiB", (1536L * 1024L).formatTraffic())
        assertEquals("2.00 GiB", (2L * 1024L * 1024L * 1024L).formatTraffic())
        assertEquals("1.25 TiB", (1280L * 1024L * 1024L * 1024L).formatTraffic())
    }

    @Test
    fun testParseConnectionsStringAndNumericPorts() {
        val json = """
            {
              "downloadTotal": 123456,
              "uploadTotal": 654321,
              "memory": 0,
              "connections": [
                {
                  "id": "conn-old",
                  "metadata": {
                    "network": "tcp",
                    "type": "TUN",
                    "host": "example.com",
                    "sniffHost": "sniff.example.com",
                    "destinationIP": "93.184.216.34",
                    "destinationPort": "443",
                    "sourceIP": "172.19.0.1",
                    "sourcePort": "51234",
                    "inboundIP": "172.19.0.1",
                    "inboundPort": "0",
                    "uid": 10234,
                    "process": "com.example.app",
                    "dnsMode": "fake-ip"
                  },
                  "upload": 100,
                  "download": 200,
                  "start": "2026-01-01T00:00:00Z",
                  "chains": ["HK-01", "Proxy"],
                  "providerChains": ["sub-a"],
                  "rule": "DOMAIN-SUFFIX",
                  "rulePayload": "example.com"
                },
                {
                  "id": "conn-new",
                  "metadata": {
                    "network": "udp",
                    "type": "HTTP",
                    "destinationIP": "1.1.1.1",
                    "destinationPort": 53,
                    "sourceIP": "127.0.0.1",
                    "sourcePort": 40000
                  },
                  "upload": 10,
                  "download": 20,
                  "start": "2026-01-01T00:00:10Z",
                  "chains": ["DIRECT"]
                }
              ]
            }
        """.trimIndent()

        val snapshot = LocalApiParser.parseConnections(json, memoryFallback = 42_000_000L)
        assertEquals(123456L, snapshot.downloadTotal)
        assertEquals(654321L, snapshot.uploadTotal)
        assertEquals(42_000_000L, snapshot.memory)
        assertEquals(2, snapshot.connections.size)

        // Sorted descending by start time
        val first = snapshot.connections[0]
        assertEquals("conn-new", first.id)
        assertEquals(53, first.destinationPort)
        assertEquals(40000, first.sourcePort)

        val second = snapshot.connections[1]
        assertEquals("conn-old", second.id)
        assertEquals(443, second.destinationPort)
        assertEquals(51234, second.sourcePort)
        assertEquals(10234L, second.uid)
        assertEquals("com.example.app", second.process)
        assertEquals("sniff.example.com", second.sniffHost)
        assertEquals(listOf("HK-01", "Proxy"), second.chains)
        assertEquals(listOf("sub-a"), second.providerChains)
    }

    @Test
    fun testParseRules() {
        val json = """
            {
              "rules": [
                {
                  "index": 0,
                  "type": "DOMAIN-SUFFIX",
                  "payload": "google.com",
                  "proxy": "Proxy",
                  "size": -1,
                  "extra": {
                    "disabled": true,
                    "hitCount": 12,
                    "hitAt": "2026-05-01T10:00:00Z",
                    "missCount": 3,
                    "missAt": "0001-01-01T00:00:00Z"
                  }
                },
                {
                  "index": 1,
                  "type": "GEOIP",
                  "payload": "CN",
                  "proxy": "DIRECT",
                  "size": 8421
                }
              ]
            }
        """.trimIndent()

        val rules = LocalApiParser.parseRules(json)
        assertEquals(2, rules.size)
        assertTrue(rules[0].disabled)
        assertEquals(12L, rules[0].hitCount)
        assertTrue(rules[0].hitAt > 0L)
        assertEquals(0L, rules[0].missAt)
        assertFalse(rules[1].disabled)
        assertEquals(8421, rules[1].size)
        assertEquals("{\"0\":true,\"2\":false}", LocalApiParser.encodeRuleDisablePatch(mapOf(0 to true, 2 to false)))
    }

    @Test
    fun testParseProvidersFiltersCompatible() {
        val rawProxyProvider = LocalApiParser.parseRawProxyProvider(
            """
            {
              "name": "airport",
              "type": "Proxy",
              "vehicleType": "HTTP",
              "updatedAt": "2026-06-01T00:00:00Z",
              "proxies": []
            }
            """.trimIndent()
        )
        val proxyProvider = LocalApiParser.toProvider(rawProxyProvider)
        assertNotNull(proxyProvider)
        assertEquals(Provider.Type.Proxy, proxyProvider!!.type)
        assertEquals(Provider.VehicleType.HTTP, proxyProvider.vehicleType)
        assertTrue(proxyProvider.updatedAt > 0L)

        val compat = LocalApiParser.parseRawProxyProvider(
            """{"name":"default","type":"Proxy","vehicleType":"Compatible"}"""
        )
        assertNull(LocalApiParser.toProvider(compat))

        val ruleProviders = LocalApiParser.parseRuleProviders(
            """
            {
              "providers": {
                "ads": {
                  "name": "ads",
                  "type": "Rule",
                  "vehicleType": "File",
                  "updatedAt": "2026-06-01T00:00:00Z"
                },
                "inline-set": {
                  "name": "inline-set",
                  "type": "Rule",
                  "vehicleType": "Inline",
                  "updatedAt": "2026-06-01T00:00:00Z"
                },
                "internal": {
                  "name": "internal",
                  "type": "Rule",
                  "vehicleType": "Compatible"
                }
              }
            }
            """.trimIndent()
        )
        assertEquals(2, ruleProviders.size)
        assertTrue(ruleProviders.any { it.name == "ads" && it.vehicleType == Provider.VehicleType.File })
        assertTrue(ruleProviders.any { it.name == "inline-set" && it.vehicleType == Provider.VehicleType.Inline })
    }

    @Test
    fun testProxyGroupsNamesSortingSubtitleAndDelay() {
        val proxiesJson = """
            {
              "proxies": {
                "GLOBAL": {
                  "name": "GLOBAL",
                  "type": "Selector",
                  "now": "Proxy",
                  "all": ["DIRECT", "Proxy", "Auto", "HiddenGroup"]
                },
                "Proxy": {
                  "name": "Proxy",
                  "type": "Selector",
                  "now": "US [BGP] 01",
                  "testUrl": "https://cp.cloudflare.com/generate_204",
                  "all": ["Auto", "US [BGP] 01", "HK [IEPL] 02", "ProviderNode"]
                },
                "Auto": {
                  "name": "Auto",
                  "type": "URLTest",
                  "now": "HK [IEPL] 02",
                  "all": ["US [BGP] 01", "HK [IEPL] 02"]
                },
                "HiddenGroup": {
                  "name": "HiddenGroup",
                  "type": "Selector",
                  "hidden": true,
                  "all": ["DIRECT"]
                },
                "US [BGP] 01": {
                  "name": "US [BGP] 01",
                  "type": "Shadowsocks",
                  "alive": true,
                  "history": [{"delay": 180}],
                  "extra": {
                    "https://cp.cloudflare.com/generate_204": {
                      "alive": true,
                      "history": [{"delay": 120}]
                    }
                  }
                },
                "HK [IEPL] 02": {
                  "name": "HK [IEPL] 02",
                  "type": "Vmess",
                  "alive": false,
                  "history": [{"delay": 0}],
                  "extra": {
                    "https://cp.cloudflare.com/generate_204": {
                      "alive": false,
                      "history": [{"delay": 50}]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val proxies = LocalApiParser.parseProxies(proxiesJson)
        val providerProxies = mapOf(
            "ProviderNode" to LocalApiParser.RawProxy(
                name = "ProviderNode",
                type = "Trojan",
                alive = true,
                history = listOf(LocalApiParser.RawDelayHistory(delay = 45)),
            )
        )

        assertEquals(emptyList<String>(), LocalApiParser.parseGroupNames(TunnelState.Mode.Direct, proxies, false))
        assertEquals(listOf("Proxy", "Auto"), LocalApiParser.parseGroupNames(TunnelState.Mode.Rule, proxies, false))
        assertEquals(listOf("Proxy"), LocalApiParser.parseGroupNames(TunnelState.Mode.Rule, proxies, true))
        assertEquals(listOf("GLOBAL", "Proxy", "Auto"), LocalApiParser.parseGroupNames(TunnelState.Mode.Global, proxies, false))

        val regex = Regex("\\[[^\\]]+\\]")
        val defaultGroup = LocalApiParser.buildProxyGroup("Proxy", proxies, providerProxies, ProxySort.Default, regex)!!
        assertEquals("Selector", defaultGroup.type)
        assertEquals("US [BGP] 01", defaultGroup.now)
        assertEquals(listOf("Auto", "US [BGP] 01", "HK [IEPL] 02", "ProviderNode"), defaultGroup.proxies.map { it.name })

        // Group keeps name as title and type as subtitle (regex skipped for groups)
        assertTrue(defaultGroup.proxies[0].isGroup)
        assertEquals("Auto", defaultGroup.proxies[0].title)
        assertEquals("URLTest", defaultGroup.proxies[0].subtitle)

        // Regular node splits title/subtitle via regex and reads extra[group.testUrl]
        assertEquals("US  01", defaultGroup.proxies[1].title)
        assertEquals("[BGP]", defaultGroup.proxies[1].subtitle)
        assertEquals(120, defaultGroup.proxies[1].delay)

        // Dead node gets MAX_DELAY (0xFFFF)
        assertEquals(LocalApiParser.MAX_DELAY, defaultGroup.proxies[2].delay)

        // Provider-only node resolved via providerProxies fallback
        assertEquals("Trojan", defaultGroup.proxies[3].type)
        assertEquals(45, defaultGroup.proxies[3].delay)

        // Delay sort puts 45 < 120 < 65535
        val delaySorted = LocalApiParser.buildProxyGroup("Proxy", proxies, providerProxies, ProxySort.Delay, regex)!!
        assertEquals(listOf("ProviderNode", "US [BGP] 01"), delaySorted.proxies.take(2).map { it.name })

        // Title sort
        val titleSorted = LocalApiParser.buildProxyGroup("Proxy", proxies, providerProxies, ProxySort.Title, null)!!
        assertEquals(listOf("Auto", "HK [IEPL] 02", "ProviderNode", "US [BGP] 01"), titleSorted.proxies.map { it.name })
    }

    @Test
    fun testTunnelModeAndLogParsing() {
        assertEquals(TunnelState.Mode.Global, LocalApiParser.parseTunnelMode("""{"mode":"global","log-level":"debug"}"""))
        assertEquals(LogMessage.Level.Debug, LocalApiParser.parseConfigLogLevel("""{"mode":"rule","log-level":"debug"}"""))

        val logMsg = LocalApiParser.parseLogEvent("""{"type":"warning","payload":"dns timeout"}""")
        assertEquals(LogMessage.Level.Warning, logMsg.level)
        assertEquals("dns timeout", logMsg.message)
    }
}
