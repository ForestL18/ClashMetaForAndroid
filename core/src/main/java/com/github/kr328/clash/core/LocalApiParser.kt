package com.github.kr328.clash.core

import com.github.kr328.clash.core.model.ConnectionItem
import com.github.kr328.clash.core.model.ConnectionSnapshot
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.MemoryInfo
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RuleInfo
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.util.parseRfc3339ToEpochMillis
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.Date

internal object LocalApiParser {
    const val DEFAULT_TEST_URL = "https://www.gstatic.com/generate_204"
    const val MAX_DELAY = 0xFFFF

    val ApiJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Serializable
    private data class RawErrorResponse(
        val message: String = "",
    )

    @Serializable
    private data class RawVersionResponse(
        val version: String = "",
    )

    @Serializable
    private data class RawConfigResponse(
        val mode: String = "rule",
        @SerialName("log-level")
        val logLevel: String = "info",
    )

    @Serializable
    private data class RawDelayResponse(
        val delay: Int = 0,
    )

    @Serializable
    private data class RawLogEvent(
        val type: String = "",
        val payload: String = "",
    )

    @Serializable
    private data class RawConnectionMetadata(
        val network: String = "",
        val type: String = "",
        val host: String = "",
        val sniffHost: String = "",
        val destinationIP: String = "",
        val destinationPort: JsonPrimitive? = null,
        val sourceIP: String = "",
        val sourcePort: JsonPrimitive? = null,
        val inboundIP: String = "",
        val inboundPort: JsonPrimitive? = null,
        val inboundName: String = "",
        val inboundUser: String = "",
        val uid: Long = 0L,
        val process: String = "",
        val processPath: String = "",
        val dnsMode: String = "",
        val remoteDestination: String = "",
    )

    @Serializable
    private data class RawConnectionTracker(
        val id: String = "",
        val metadata: RawConnectionMetadata? = null,
        val upload: Long = 0L,
        val download: Long = 0L,
        val start: String = "",
        val chains: List<String>? = null,
        val providerChains: List<String>? = null,
        val rule: String = "",
        val rulePayload: String = "",
    )

    @Serializable
    private data class RawConnectionSnapshot(
        val downloadTotal: Long = 0L,
        val uploadTotal: Long = 0L,
        val memory: Long = 0L,
        val connections: List<RawConnectionTracker?>? = null,
    )

    @Serializable
    private data class RawRuleExtra(
        val disabled: Boolean = false,
        val hitCount: Long = 0L,
        val hitAt: String = "",
        val missCount: Long = 0L,
        val missAt: String = "",
    )

    @Serializable
    private data class RawRuleItem(
        val index: Int = -1,
        val type: String = "",
        val payload: String = "",
        val proxy: String = "",
        val size: Int = -1,
        val extra: RawRuleExtra? = null,
    )

    @Serializable
    private data class RawRulesResponse(
        val rules: List<RawRuleItem?>? = null,
    )

    @Serializable
    internal data class RawDelayHistory(
        val time: String = "",
        val delay: Int = 0,
    )

    @Serializable
    internal data class RawProxyState(
        val alive: Boolean = false,
        val history: List<RawDelayHistory>? = null,
    )

    @Serializable
    internal data class RawProxy(
        val name: String = "",
        val type: String = "",
        val now: String = "",
        val all: List<String>? = null,
        val testUrl: String = "",
        val expectedStatus: String = "",
        val hidden: Boolean = false,
        val alive: Boolean = false,
        val history: List<RawDelayHistory>? = null,
        val extra: Map<String, RawProxyState>? = null,
    )

    @Serializable
    private data class RawProxiesResponse(
        val proxies: Map<String, RawProxy?>? = null,
    )

    @Serializable
    internal data class RawProxyProvider(
        val name: String = "",
        val type: String = "",
        val vehicleType: String = "",
        val updatedAt: String = "",
        val proxies: List<RawProxy?>? = null,
    )

    @Serializable
    private data class RawRuleProvider(
        val name: String = "",
        val type: String = "",
        val vehicleType: String = "",
        val updatedAt: String = "",
    )

    @Serializable
    private data class RawRuleProvidersResponse(
        val providers: Map<String, RawRuleProvider?>? = null,
    )

    fun extractErrorMessage(body: String, fallback: String): String {
        if (body.isBlank()) return fallback
        return runCatching {
            ApiJson.decodeFromString(RawErrorResponse.serializer(), body).message
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: body.trim().ifBlank { fallback }
    }

    fun parseVersion(body: String): String {
        return ApiJson.decodeFromString(RawVersionResponse.serializer(), body).version
    }

    fun parseTunnelMode(body: String): TunnelState.Mode {
        val raw = ApiJson.decodeFromString(RawConfigResponse.serializer(), body)
        return when (raw.mode.lowercase()) {
            "direct" -> TunnelState.Mode.Direct
            "global" -> TunnelState.Mode.Global
            "rule" -> TunnelState.Mode.Rule
            "script" -> TunnelState.Mode.Script
            else -> TunnelState.Mode.Rule
        }
    }

    fun parseConfigLogLevel(body: String): LogMessage.Level {
        val raw = ApiJson.decodeFromString(RawConfigResponse.serializer(), body)
        return parseLogLevel(raw.logLevel, defaultLevel = LogMessage.Level.Info)
    }

    fun parseLogLevel(value: String, defaultLevel: LogMessage.Level = LogMessage.Level.Unknown): LogMessage.Level {
        return when (value.lowercase()) {
            "debug" -> LogMessage.Level.Debug
            "info" -> LogMessage.Level.Info
            "warning", "warn" -> LogMessage.Level.Warning
            "error" -> LogMessage.Level.Error
            "silent" -> LogMessage.Level.Silent
            else -> defaultLevel
        }
    }

    fun logLevelApiName(level: LogMessage.Level): String {
        return when (level) {
            LogMessage.Level.Debug -> "debug"
            LogMessage.Level.Info -> "info"
            LogMessage.Level.Warning -> "warning"
            LogMessage.Level.Error -> "error"
            LogMessage.Level.Silent -> "silent"
            LogMessage.Level.Unknown -> "info"
        }
    }

    fun parseLogEvent(body: String): LogMessage {
        val raw = ApiJson.decodeFromString(RawLogEvent.serializer(), body)
        return LogMessage(
            level = parseLogLevel(raw.type),
            message = raw.payload,
            time = Date(),
        )
    }

    fun parseTraffic(body: String): TrafficSnapshot {
        return ApiJson.decodeFromString(TrafficSnapshot.serializer(), body)
    }

    fun parseMemory(body: String): MemoryInfo {
        return ApiJson.decodeFromString(MemoryInfo.serializer(), body)
    }

    fun parseDelay(body: String): Int {
        val delay = ApiJson.decodeFromString(RawDelayResponse.serializer(), body).delay
        return if (delay > 0) delay else MAX_DELAY
    }

    fun parseConnections(body: String, memoryFallback: Long = 0L): ConnectionSnapshot {
        val raw = ApiJson.decodeFromString(RawConnectionSnapshot.serializer(), body)
        val items = raw.connections.orEmpty().mapNotNull { info ->
            if (info == null) return@mapNotNull null
            val meta = info.metadata
            ConnectionItem(
                id = info.id,
                network = meta?.network.orEmpty(),
                type = meta?.type.orEmpty(),
                host = meta?.host.orEmpty(),
                sniffHost = meta?.sniffHost.orEmpty(),
                destinationIP = meta?.destinationIP.orEmpty(),
                destinationPort = meta?.destinationPort.toPortInt(),
                sourceIP = meta?.sourceIP.orEmpty(),
                sourcePort = meta?.sourcePort.toPortInt(),
                inboundIP = meta?.inboundIP.orEmpty(),
                inboundPort = meta?.inboundPort.toPortInt(),
                inboundName = meta?.inboundName.orEmpty(),
                inboundUser = meta?.inboundUser.orEmpty(),
                uid = meta?.uid ?: 0L,
                process = meta?.process.orEmpty(),
                processPath = meta?.processPath.orEmpty(),
                dnsMode = meta?.dnsMode.orEmpty(),
                remoteDestination = meta?.remoteDestination.orEmpty(),
                rule = info.rule,
                rulePayload = info.rulePayload,
                chains = info.chains.orEmpty(),
                providerChains = info.providerChains.orEmpty(),
                upload = info.upload,
                download = info.download,
                start = parseRfc3339ToEpochMillis(info.start),
            )
        }.sortedWith(compareByDescending<ConnectionItem> { it.start }.thenBy { it.id })

        return ConnectionSnapshot(
            downloadTotal = raw.downloadTotal,
            uploadTotal = raw.uploadTotal,
            memory = if (raw.memory > 0L) raw.memory else memoryFallback,
            connections = items,
        )
    }

    fun parseRules(body: String): List<RuleInfo> {
        val raw = ApiJson.decodeFromString(RawRulesResponse.serializer(), body)
        return raw.rules.orEmpty().mapIndexedNotNull { fallbackIndex, item ->
            if (item == null) return@mapIndexedNotNull null
            val extra = item.extra
            RuleInfo(
                index = if (item.index >= 0) item.index else fallbackIndex,
                type = item.type,
                payload = item.payload,
                proxy = item.proxy,
                size = item.size,
                disabled = extra?.disabled ?: false,
                hitCount = extra?.hitCount ?: 0L,
                hitAt = parseRfc3339ToEpochMillis(extra?.hitAt.orEmpty()),
                missCount = extra?.missCount ?: 0L,
                missAt = parseRfc3339ToEpochMillis(extra?.missAt.orEmpty()),
            )
        }
    }

    fun parseProxies(body: String): Map<String, RawProxy> {
        val raw = ApiJson.decodeFromString(RawProxiesResponse.serializer(), body)
        val result = LinkedHashMap<String, RawProxy>()
        raw.proxies.orEmpty().forEach { (key, value) ->
            if (value != null) {
                result[key] = if (value.name.isEmpty()) value.copy(name = key) else value
            }
        }
        return result
    }

    fun parseSingleProxy(body: String): RawProxy {
        return ApiJson.decodeFromString(RawProxy.serializer(), body)
    }

    fun parseRawProxyProvider(body: String): RawProxyProvider {
        return ApiJson.decodeFromString(RawProxyProvider.serializer(), body)
    }

    fun toProvider(raw: RawProxyProvider): Provider? {
        val vehicleType = parseVehicleType(raw.vehicleType) ?: return null
        if (vehicleType == Provider.VehicleType.Compatible) return null
        val type = parseProviderType(raw.type) ?: Provider.Type.Proxy
        return Provider(
            name = raw.name,
            type = type,
            vehicleType = vehicleType,
            updatedAt = parseRfc3339ToEpochMillis(raw.updatedAt),
        )
    }

    fun parseRuleProviders(body: String): List<Provider> {
        val raw = ApiJson.decodeFromString(RawRuleProvidersResponse.serializer(), body)
        return raw.providers.orEmpty().values.mapNotNull { item ->
            if (item == null) return@mapNotNull null
            val vehicleType = parseVehicleType(item.vehicleType) ?: return@mapNotNull null
            if (vehicleType == Provider.VehicleType.Compatible) return@mapNotNull null
            val type = parseProviderType(item.type) ?: Provider.Type.Rule
            Provider(
                name = item.name,
                type = type,
                vehicleType = vehicleType,
                updatedAt = parseRfc3339ToEpochMillis(item.updatedAt),
            )
        }
    }

    fun parseGroupNames(
        mode: TunnelState.Mode,
        proxies: Map<String, RawProxy>,
        excludeNotSelectable: Boolean,
    ): List<String> {
        if (mode == TunnelState.Mode.Direct) {
            return emptyList()
        }

        val globalAll = proxies["GLOBAL"]?.all.orEmpty()
        val result = ArrayList<String>(globalAll.size + 1)

        if (mode == TunnelState.Mode.Global && proxies.containsKey("GLOBAL")) {
            result.add("GLOBAL")
        }

        for (name in globalAll) {
            val proxy = proxies[name] ?: continue
            if (proxy.all == null || proxy.hidden) continue
            if (!excludeNotSelectable || proxy.type == "Selector") {
                result.add(name)
            }
        }

        return result
    }

    fun buildProxyGroup(
        name: String,
        proxies: Map<String, RawProxy>,
        providerProxies: Map<String, RawProxy>,
        sort: ProxySort,
        subtitleRegex: Regex?,
    ): ProxyGroup? {
        val group = proxies[name] ?: return null
        val members = group.all ?: return null
        val groupTestUrl = group.testUrl.takeIf { it.isNotBlank() } ?: DEFAULT_TEST_URL

        val items = members.map { memberName ->
            val member = proxies[memberName] ?: providerProxies[memberName]
            val isGroup = member?.all != null
            val memberType = member?.type.orEmpty()

            var title = memberName
            var subtitle = memberType

            if (!isGroup && subtitleRegex != null) {
                val match = subtitleRegex.find(memberName)
                if (match != null) {
                    title = memberName.removeRange(match.range)
                    subtitle = match.value
                }
            }

            Proxy(
                name = memberName,
                title = title.trim(),
                subtitle = subtitle.trim(),
                type = memberType,
                delay = resolveDelay(member, groupTestUrl),
                isGroup = isGroup,
            )
        }

        val sorted = when (sort) {
            ProxySort.Title -> items.sortedBy { it.title }
            ProxySort.Delay -> items.sortedBy { it.delay }
            ProxySort.Default -> items
        }

        return ProxyGroup(
            type = group.type,
            proxies = sorted,
            now = group.now,
        )
    }

    fun encodeSelectorPayload(name: String): String {
        return buildJsonObject {
            put("name", name)
        }.toString()
    }

    fun encodeRuleDisablePatch(changes: Map<Int, Boolean>): String {
        return buildJsonObject {
            changes.forEach { (index, disabled) ->
                if (index >= 0) {
                    put(index.toString(), disabled)
                }
            }
        }.toString()
    }

    private fun resolveDelay(member: RawProxy?, groupTestUrl: String): Int {
        if (member == null) return MAX_DELAY
        val extra = member.extra
        if (!extra.isNullOrEmpty()) {
            val exact = extra[groupTestUrl]
            if (exact != null) {
                return extractDelay(exact.alive, exact.history)
            }
            val firstExtra = extra.entries.firstOrNull { it.key.isNotEmpty() }?.value
            if (firstExtra != null) {
                return extractDelay(firstExtra.alive, firstExtra.history)
            }
        }
        return extractDelay(member.alive, member.history)
    }

    private fun extractDelay(alive: Boolean, history: List<RawDelayHistory>?): Int {
        val last = history?.lastOrNull()?.delay ?: 0
        return if (!alive || last <= 0) MAX_DELAY else last
    }

    private fun JsonPrimitive?.toPortInt(): Int {
        return this?.contentOrNull?.toIntOrNull() ?: 0
    }

    private fun parseProviderType(value: String): Provider.Type? {
        return when (value) {
            "Proxy" -> Provider.Type.Proxy
            "Rule" -> Provider.Type.Rule
            else -> null
        }
    }

    private fun parseVehicleType(value: String): Provider.VehicleType? {
        return when (value) {
            "HTTP" -> Provider.VehicleType.HTTP
            "File" -> Provider.VehicleType.File
            "Inline" -> Provider.VehicleType.Inline
            "Compatible" -> Provider.VehicleType.Compatible
            else -> null
        }
    }
}
