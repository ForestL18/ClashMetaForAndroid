package com.github.kr328.clash.core

import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.core.bridge.Bridge
import com.github.kr328.clash.core.bridge.ClashException
import com.github.kr328.clash.core.bridge.FetchCallback
import com.github.kr328.clash.core.bridge.LocalApiCallback
import com.github.kr328.clash.core.bridge.LocalApiResponse
import com.github.kr328.clash.core.bridge.TunInterface
import com.github.kr328.clash.core.model.AgeKeyPair
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.ConnectionSnapshot
import com.github.kr328.clash.core.model.FetchStatus
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.MemoryInfo
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RuleInfo
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.model.UiConfiguration
import com.github.kr328.clash.core.util.encodePathSegment
import com.github.kr328.clash.core.util.encodeQueryParam
import com.github.kr328.clash.core.util.parseInetSocketAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.net.InetSocketAddress
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object Clash {
    enum class OverrideSlot {
        Persist, Session
    }

    private const val DEFAULT_TIMEOUT_MS = 10_000
    private const val HEALTH_CHECK_TIMEOUT_MS = 15_000
    private const val PROVIDER_UPDATE_TIMEOUT_MS = 60_000
    private const val PROXY_CACHE_TTL_MS = 300L

    private val ConfigurationOverrideJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private data class ProxySnapshot(
        val timestampMs: Long,
        val mode: TunnelState.Mode,
        val proxies: Map<String, LocalApiParser.RawProxy>,
        val providerProxiesLoaded: Boolean = false,
        val providerProxies: Map<String, LocalApiParser.RawProxy> = emptyMap(),
    )

    private object ProxySnapshotCache {
        private val lock = Any()
        private var snapshot: ProxySnapshot? = null
        private var cachedUiConfig: UiConfiguration? = null
        private var cachedPatternText: String? = null
        private var cachedSubtitleRegex: Regex? = null

        private fun nowMs(): Long = System.nanoTime() / 1_000_000L

        fun invalidate() {
            synchronized(lock) {
                snapshot = null
                cachedUiConfig = null
            }
        }

        fun getUiConfiguration(): UiConfiguration {
            synchronized(lock) {
                cachedUiConfig?.let { return it }
            }
            val loaded = queryConfigurationUncached()
            synchronized(lock) {
                cachedUiConfig = loaded
            }
            return loaded
        }

        fun getSubtitleRegex(pattern: String): Regex? {
            if (pattern.isEmpty()) return null
            synchronized(lock) {
                if (cachedPatternText == pattern) {
                    return cachedSubtitleRegex
                }
            }
            val compiled = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                .onFailure { Log.w("Compile ui-subtitle-pattern failed: ${it.message}") }
                .getOrNull()
            synchronized(lock) {
                cachedPatternText = pattern
                cachedSubtitleRegex = compiled
            }
            return compiled
        }

        fun getSnapshot(): ProxySnapshot {
            val now = nowMs()
            synchronized(lock) {
                val current = snapshot
                if (current != null && now - current.timestampMs <= PROXY_CACHE_TTL_MS) {
                    return current
                }
            }

            val mode = queryTunnelState().mode
            val proxiesResp = callLocalApi("GET", "/proxies")
            val proxies = if (proxiesResp.isSuccessful) {
                LocalApiParser.parseProxies(proxiesResp.bodyText)
            } else {
                emptyMap()
            }

            val fresh = ProxySnapshot(
                timestampMs = nowMs(),
                mode = mode,
                proxies = proxies,
            )
            synchronized(lock) {
                snapshot = fresh
            }
            return fresh
        }

        fun ensureProviderProxies(current: ProxySnapshot): ProxySnapshot {
            if (current.providerProxiesLoaded) return current
            val uiConfig = getUiConfiguration()
            val merged = LinkedHashMap<String, LocalApiParser.RawProxy>()
            for (providerName in uiConfig.proxyProviderNames) {
                val resp = runCatching {
                    callLocalApi("GET", "/providers/proxies/${encodePathSegment(providerName)}")
                }.getOrNull() ?: continue
                if (!resp.isSuccessful) continue
                val rawProvider = runCatching {
                    LocalApiParser.parseRawProxyProvider(resp.bodyText)
                }.getOrNull() ?: continue
                rawProvider.proxies.orEmpty().forEach { proxy ->
                    if (proxy != null && proxy.name.isNotEmpty()) {
                        merged.putIfAbsent(proxy.name, proxy)
                    }
                }
            }
            val updated = current.copy(
                providerProxiesLoaded = true,
                providerProxies = merged,
            )
            synchronized(lock) {
                if (snapshot?.timestampMs == current.timestampMs) {
                    snapshot = updated
                }
            }
            return updated
        }
    }

    fun reset() {
        ProxySnapshotCache.invalidate()
        Bridge.nativeReset()
    }

    fun forceGc() {
        Bridge.nativeForceGc()
    }

    fun suspendCore(suspended: Boolean) {
        // Triggered by ACTION_SCREEN_OFF/ACTION_SCREEN_ON.
        // Intentionally a no-op: calling mihomo's Tunnel.OnSuspend/OnRunning stops
        // processing new incoming connections while the screen is locked.
    }

    fun callLocalApi(
        method: String,
        path: String,
        body: ByteArray? = null,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): LocalApiResponse {
        return Bridge.nativeCallLocalApi(method, path, body, timeoutMs)
    }

    fun callLocalApi(
        method: String,
        path: String,
        body: String?,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): LocalApiResponse {
        return callLocalApi(method, path, body?.encodeToByteArray(), timeoutMs)
    }

    fun subscribeLocalApi(
        method: String,
        path: String,
        body: ByteArray? = null,
        capacity: Int = Channel.CONFLATED,
        onBufferOverflow: BufferOverflow = BufferOverflow.DROP_OLDEST,
    ): ReceiveChannel<LocalApiResponse> {
        return subscribeLocalApiInternal(
            method = method,
            path = path,
            body = body,
            capacity = capacity,
            onBufferOverflow = onBufferOverflow,
            failOnNon2xx = false,
            initialItem = null,
            parser = { it },
        )
    }

    fun queryCoreVersion(): String {
        val resp = callLocalApi("GET", "/version")
        if (!resp.isSuccessful) {
            throw ClashException(
                LocalApiParser.extractErrorMessage(resp.bodyText, "GET /version failed (${resp.status})")
            )
        }
        return LocalApiParser.parseVersion(resp.bodyText)
    }

    fun queryTunnelState(): TunnelState {
        val resp = callLocalApi("GET", "/configs")
        if (!resp.isSuccessful) {
            return TunnelState(TunnelState.Mode.Rule)
        }
        return TunnelState(LocalApiParser.parseTunnelMode(resp.bodyText))
    }

    fun queryTraffic(): TrafficSnapshot {
        val resp = callLocalApi("GET", "/traffic")
        if (!resp.isSuccessful) {
            return TrafficSnapshot()
        }
        return LocalApiParser.parseTraffic(resp.bodyText)
    }

    fun subscribeTraffic(): ReceiveChannel<TrafficSnapshot> {
        return subscribeLocalApiInternal(
            method = "GET",
            path = "/traffic",
            body = null,
            capacity = Channel.CONFLATED,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            failOnNon2xx = true,
            initialItem = null,
            parser = { LocalApiParser.parseTraffic(it.bodyText) },
        )
    }

    fun queryMemory(): MemoryInfo {
        val resp = callLocalApi("GET", "/memory")
        if (!resp.isSuccessful) {
            return MemoryInfo()
        }
        return LocalApiParser.parseMemory(resp.bodyText)
    }

    fun subscribeMemory(): ReceiveChannel<MemoryInfo> {
        return subscribeLocalApiInternal(
            method = "GET",
            path = "/memory",
            body = null,
            capacity = Channel.CONFLATED,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            failOnNon2xx = true,
            initialItem = null,
            parser = { LocalApiParser.parseMemory(it.bodyText) },
        )
    }

    fun queryConnections(): ConnectionSnapshot {
        val memInuse = runCatching { queryMemory().inuse }.getOrDefault(0L)
        val resp = callLocalApi("GET", "/connections")
        if (!resp.isSuccessful) {
            return ConnectionSnapshot(memory = memInuse)
        }
        return LocalApiParser.parseConnections(resp.bodyText, memoryFallback = memInuse)
    }

    fun subscribeConnections(intervalMs: Long = 1000L): ReceiveChannel<ConnectionSnapshot> {
        require(intervalMs > 0L) { "intervalMs must be > 0" }
        return subscribeLocalApiInternal(
            method = "GET",
            path = "/connections?interval=$intervalMs",
            body = null,
            capacity = Channel.CONFLATED,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            failOnNon2xx = true,
            initialItem = null,
            parser = { LocalApiParser.parseConnections(it.bodyText) },
        )
    }

    fun closeConnection(id: String): Boolean {
        if (id.isEmpty()) return closeAllConnections()
        return callLocalApi("DELETE", "/connections/${encodePathSegment(id)}").isSuccessful
    }

    fun closeAllConnections(): Boolean {
        return callLocalApi("DELETE", "/connections").isSuccessful
    }

    fun queryRules(): List<RuleInfo> {
        val resp = callLocalApi("GET", "/rules")
        if (!resp.isSuccessful) {
            return emptyList()
        }
        return LocalApiParser.parseRules(resp.bodyText)
    }

    fun setRuleDisabled(index: Int, disabled: Boolean): Boolean {
        if (index < 0) return false
        return setRulesDisabled(mapOf(index to disabled))
    }

    fun setRulesDisabled(changes: Map<Int, Boolean>): Boolean {
        if (changes.isEmpty()) return true
        val payload = LocalApiParser.encodeRuleDisablePatch(changes)
        return callLocalApi("PATCH", "/rules/disable", payload).isSuccessful
    }

    fun notifyDnsChanged(dns: List<String>) {
        Bridge.nativeNotifyDnsChanged(dns.toSet().joinToString(separator = ","))
    }

    fun notifyTimeZoneChanged(name: String, offset: Int) {
        Bridge.nativeNotifyTimeZoneChanged(name, offset)
    }

    fun notifyInstalledAppsChanged(uids: List<Pair<Int, String>>) {
        val uidList = uids.joinToString(separator = ",") { "${it.first}:${it.second}" }

        Bridge.nativeNotifyInstalledAppChanged(uidList)
    }

    fun startTun(
        fd: Int,
        stack: String,
        gateway: String,
        portal: String,
        dns: String,
        disableIcmpForwarding: Boolean,
        markSocket: (Int) -> Boolean,
        querySocketUid: (protocol: Int, source: InetSocketAddress, target: InetSocketAddress) -> Int
    ) {
        Bridge.nativeStartTun(fd, stack, gateway, portal, dns, disableIcmpForwarding, object : TunInterface {
            override fun markSocket(fd: Int) {
                markSocket(fd)
            }

            override fun querySocketUid(protocol: Int, source: String, target: String): Int {
                return querySocketUid(
                    protocol,
                    parseInetSocketAddress(source),
                    parseInetSocketAddress(target)
                )
            }
        })
    }

    fun stopTun() {
        Bridge.nativeStopTun()
    }

    fun startHttp(listenAt: String): String? {
        return Bridge.nativeStartHttp(listenAt)
    }

    fun stopHttp() {
        Bridge.nativeStopHttp()
    }

    fun queryGroupNames(excludeNotSelectable: Boolean): List<String> {
        val snapshot = ProxySnapshotCache.getSnapshot()
        return LocalApiParser.parseGroupNames(snapshot.mode, snapshot.proxies, excludeNotSelectable)
    }

    fun queryGroup(name: String, sort: ProxySort): ProxyGroup {
        var snapshot = ProxySnapshotCache.getSnapshot()
        val group = snapshot.proxies[name] ?: return ProxyGroup("Unknown", emptyList(), "")
        val members = group.all ?: return ProxyGroup("Unknown", emptyList(), "")

        if (!snapshot.providerProxiesLoaded && members.any { it !in snapshot.proxies }) {
            snapshot = ProxySnapshotCache.ensureProviderProxies(snapshot)
        }

        val uiConfig = ProxySnapshotCache.getUiConfiguration()
        val subtitleRegex = ProxySnapshotCache.getSubtitleRegex(uiConfig.uiSubtitlePattern)

        return LocalApiParser.buildProxyGroup(
            name = name,
            proxies = snapshot.proxies,
            providerProxies = snapshot.providerProxies,
            sort = sort,
            subtitleRegex = subtitleRegex,
        ) ?: ProxyGroup("Unknown", emptyList(), "")
    }

    suspend fun healthCheck(name: String) = withContext(Dispatchers.IO) {
        try {
            val encodedName = encodePathSegment(name)
            val groupResp = callLocalApi("GET", "/proxies/$encodedName")
            val rawGroup = if (groupResp.isSuccessful) {
                runCatching { LocalApiParser.parseSingleProxy(groupResp.bodyText) }.getOrNull()
            } else {
                null
            }

            val testUrl = rawGroup?.testUrl?.takeIf { it.isNotBlank() }
                ?: LocalApiParser.DEFAULT_TEST_URL
            val expected = rawGroup?.expectedStatus?.trim().orEmpty()

            val query = buildString {
                append("/group/")
                append(encodedName)
                append("/delay?url=")
                append(encodeQueryParam(testUrl))
                append("&timeout=5000&keep-fixed=true")
                if (expected.isNotEmpty() && expected != "*") {
                    append("&expected=")
                    append(encodeQueryParam(expected))
                }
            }

            // HTTP 504 ("all proxies timeout") is a normal delay test outcome; ignore non-2xx.
            runCatching {
                callLocalApi("GET", query, timeoutMs = HEALTH_CHECK_TIMEOUT_MS)
            }.onFailure {
                Log.w("Health check for `$name` failed: ${it.message}")
            }
        } finally {
            ProxySnapshotCache.invalidate()
        }
    }

    suspend fun testProxyDelay(
        name: String,
        url: String = LocalApiParser.DEFAULT_TEST_URL,
        timeoutMs: Int = 5000,
        expectedStatus: String = "",
    ): Int = withContext(Dispatchers.IO) {
        try {
            val effectiveUrl = url.ifBlank { LocalApiParser.DEFAULT_TEST_URL }
            val effectiveTimeout = timeoutMs.coerceIn(100, 60_000)
            val query = buildString {
                append("/proxies/")
                append(encodePathSegment(name))
                append("/delay?url=")
                append(encodeQueryParam(effectiveUrl))
                append("&timeout=")
                append(effectiveTimeout)
                val trimmedExpected = expectedStatus.trim()
                if (trimmedExpected.isNotEmpty() && trimmedExpected != "*") {
                    append("&expected=")
                    append(encodeQueryParam(trimmedExpected))
                }
            }
            val resp = callLocalApi("GET", query, timeoutMs = effectiveTimeout + 5_000)
            if (!resp.isSuccessful) {
                LocalApiParser.MAX_DELAY
            } else {
                LocalApiParser.parseDelay(resp.bodyText)
            }
        } finally {
            ProxySnapshotCache.invalidate()
        }
    }

    fun patchSelector(selector: String, name: String): Boolean {
        val resp = callLocalApi(
            method = "PUT",
            path = "/proxies/${encodePathSegment(selector)}",
            body = LocalApiParser.encodeSelectorPayload(name),
        )
        ProxySnapshotCache.invalidate()
        if (!resp.isSuccessful) {
            Log.w("Patch selector `$selector` -> `$name` failed (${resp.status}): ${resp.bodyText}")
            return false
        }

        // Preserve CMFA's closeConnByGroup semantics: close active connections traversing this group.
        runCatching {
            val connResp = callLocalApi("GET", "/connections")
            if (connResp.isSuccessful) {
                val snapshot = LocalApiParser.parseConnections(connResp.bodyText)
                snapshot.connections.forEach { conn ->
                    if (conn.chains.contains(selector)) {
                        closeConnection(conn.id)
                    }
                }
            }
        }.onFailure {
            Log.w("Close connections by group `$selector` failed: ${it.message}")
        }

        return true
    }

    fun unfixProxy(group: String): Boolean {
        val resp = callLocalApi("DELETE", "/proxies/${encodePathSegment(group)}")
        ProxySnapshotCache.invalidate()
        return resp.isSuccessful
    }

    fun fetchAndValid(
        path: File,
        url: String,
        force: Boolean,
        reportStatus: (FetchStatus) -> Unit
    ): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().apply {
            Bridge.nativeFetchAndValid(
                object : FetchCallback {
                    override fun report(statusJson: String) {
                        reportStatus(
                            Json.Default.decodeFromString(
                                FetchStatus.serializer(),
                                statusJson
                            )
                        )
                    }

                    override fun complete(error: String?) {
                        if (error != null)
                            completeExceptionally(ClashException(error))
                        else
                            complete(Unit)
                    }
                },
                path.absolutePath,
                url,
                force
            )
        }
    }

    fun load(path: File): CompletableDeferred<Unit> {
        val deferred = CompletableDeferred<Unit>()
        deferred.invokeOnCompletion {
            ProxySnapshotCache.invalidate()
        }
        Bridge.nativeLoad(deferred, path.absolutePath)
        return deferred
    }

    fun queryProviders(): List<Provider> {
        val result = ArrayList<Provider>()
        val uiConfig = ProxySnapshotCache.getUiConfiguration()

        for (providerName in uiConfig.proxyProviderNames) {
            val resp = runCatching {
                callLocalApi("GET", "/providers/proxies/${encodePathSegment(providerName)}")
            }.getOrNull() ?: continue
            if (!resp.isSuccessful) continue
            val raw = runCatching {
                LocalApiParser.parseRawProxyProvider(resp.bodyText)
            }.getOrNull() ?: continue
            LocalApiParser.toProvider(raw)?.let(result::add)
        }

        val ruleResp = runCatching { callLocalApi("GET", "/providers/rules") }.getOrNull()
        if (ruleResp != null && ruleResp.isSuccessful) {
            runCatching { LocalApiParser.parseRuleProviders(ruleResp.bodyText) }
                .getOrNull()
                ?.let(result::addAll)
        }

        return result
    }

    suspend fun updateProvider(type: Provider.Type, name: String) = withContext(Dispatchers.IO) {
        val segment = when (type) {
            Provider.Type.Proxy -> "proxies"
            Provider.Type.Rule -> "rules"
        }
        try {
            val resp = callLocalApi(
                method = "PUT",
                path = "/providers/$segment/${encodePathSegment(name)}",
                timeoutMs = PROVIDER_UPDATE_TIMEOUT_MS,
            )
            if (!resp.isSuccessful) {
                throw ClashException(
                    LocalApiParser.extractErrorMessage(
                        resp.bodyText,
                        "Update provider `$name` failed (${resp.status})"
                    )
                )
            }
        } finally {
            ProxySnapshotCache.invalidate()
        }
    }

    suspend fun healthCheckProvider(name: String) = withContext(Dispatchers.IO) {
        try {
            val resp = callLocalApi(
                method = "GET",
                path = "/providers/proxies/${encodePathSegment(name)}/healthcheck",
                timeoutMs = PROVIDER_UPDATE_TIMEOUT_MS,
            )
            if (!resp.isSuccessful) {
                throw ClashException(
                    LocalApiParser.extractErrorMessage(
                        resp.bodyText,
                        "Health check provider `$name` failed (${resp.status})"
                    )
                )
            }
        } finally {
            ProxySnapshotCache.invalidate()
        }
    }

    fun queryOverride(slot: OverrideSlot): ConfigurationOverride {
        return try {
            ConfigurationOverrideJson.decodeFromString(
                ConfigurationOverride.serializer(),
                Bridge.nativeReadOverride(slot.ordinal)
            )
        } catch (e: Exception) {
            ConfigurationOverride()
        }
    }

    fun patchOverride(slot: OverrideSlot, configuration: ConfigurationOverride) {
        Bridge.nativeWriteOverride(
            slot.ordinal,
            ConfigurationOverrideJson.encodeToString(
                ConfigurationOverride.serializer(),
                configuration
            )
        )
        ProxySnapshotCache.invalidate()
    }

    fun clearOverride(slot: OverrideSlot) {
        Bridge.nativeClearOverride(slot.ordinal)
        ProxySnapshotCache.invalidate()
    }

    fun queryConfiguration(): UiConfiguration {
        return ProxySnapshotCache.getUiConfiguration()
    }

    private fun queryConfigurationUncached(): UiConfiguration {
        return runCatching {
            LocalApiParser.ApiJson.decodeFromString(
                UiConfiguration.serializer(),
                Bridge.nativeQueryConfiguration()
            )
        }.getOrDefault(UiConfiguration())
    }

    fun subscribeLogcat(level: LogMessage.Level? = null): ReceiveChannel<LogMessage> {
        val effectiveLevel = if (level != null && level != LogMessage.Level.Unknown) {
            level
        } else {
            runCatching {
                val resp = callLocalApi("GET", "/configs")
                if (resp.isSuccessful) LocalApiParser.parseConfigLogLevel(resp.bodyText) else LogMessage.Level.Info
            }.getOrDefault(LogMessage.Level.Info)
        }

        val levelText = LocalApiParser.logLevelApiName(effectiveLevel)
        val initialMessage = LogMessage(
            level = LogMessage.Level.Info,
            message = "[APP] Logcat level: $levelText",
            time = Date(),
        )

        return subscribeLocalApiInternal(
            method = "GET",
            path = "/logs?level=${encodeQueryParam(levelText)}",
            body = null,
            capacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            failOnNon2xx = true,
            initialItem = initialMessage,
            parser = { LocalApiParser.parseLogEvent(it.bodyText) },
        )
    }

    fun flushFakeIpCache(): Boolean {
        return callLocalApi("POST", "/cache/fakeip/flush").isSuccessful
    }

    fun flushDnsCache(): Boolean {
        return callLocalApi("POST", "/cache/dns/flush").isSuccessful
    }

    fun queryDns(name: String, type: String = "A"): String? {
        val path = "/dns/query?name=${encodeQueryParam(name)}&type=${encodeQueryParam(type)}"
        val resp = callLocalApi("GET", path)
        return if (resp.isSuccessful) resp.bodyText else null
    }

    fun queryDoH(dnsMessage: ByteArray): ByteArray? {
        val resp = callLocalApi("POST", "/dns-query", dnsMessage)
        return if (resp.isSuccessful) resp.body else null
    }

    fun setAgeSecretKey(key: String?) {
        Bridge.nativeSetAgeSecretKey(key)
    }

    fun genX25519KeyPair(): AgeKeyPair {
        return parseAgeKeyPair(checkNotNull(Bridge.nativeGenX25519KeyPair()))
    }

    fun genHybridKeyPair(): AgeKeyPair {
        return parseAgeKeyPair(checkNotNull(Bridge.nativeGenHybridKeyPair()))
    }

    fun veritySecretKeys(vararg secretKeys: String): Boolean {
        return Bridge.nativeVeritySecretKeys(secretKeys.firstOrNull() ?: "")
    }

    fun toPublicKeys(vararg secretKeys: String): List<String> {
        return Bridge.nativeToPublicKeys(secretKeys.firstOrNull() ?: "")
            ?.let { Json.Default.decodeFromString(ListSerializer(String.serializer()), it) }
            ?: emptyList()
    }

    fun verityPublicKeys(vararg publicKeys: String): Boolean {
        return Bridge.nativeVerityPublicKeys(publicKeys.firstOrNull() ?: "")
    }

    private fun parseAgeKeyPair(value: String): AgeKeyPair {
        return Json.Default.decodeFromString(AgeKeyPair.serializer(), value)
    }

    private fun <T> subscribeLocalApiInternal(
        method: String,
        path: String,
        body: ByteArray?,
        capacity: Int,
        onBufferOverflow: BufferOverflow,
        failOnNon2xx: Boolean,
        initialItem: T?,
        parser: (LocalApiResponse) -> T?,
    ): ReceiveChannel<T> {
        val channel = Channel<T>(capacity, onBufferOverflow)
        if (initialItem != null) {
            channel.trySend(initialItem)
        }

        val subId = AtomicLong(0L)
        val closedEarly = AtomicBoolean(false)

        channel.invokeOnClose {
            closedEarly.set(true)
            val id = subId.getAndSet(0L)
            if (id > 0L) {
                Bridge.nativeUnsubscribeLocalApi(id)
            }
        }

        val callback = object : LocalApiCallback {
            override fun onEvent(status: Int, payload: ByteArray): Boolean {
                if (closedEarly.get()) return false
                val response = LocalApiResponse(status, payload)
                if (failOnNon2xx && !response.isSuccessful) {
                    val msg = LocalApiParser.extractErrorMessage(
                        response.bodyText,
                        "Local API $method $path failed ($status)"
                    )
                    channel.close(ClashException(msg))
                    return false
                }
                val item = runCatching { parser(response) }
                    .onFailure { Log.w("Parse LocalClient event for $path failed: ${it.message}") }
                    .getOrNull()
                    ?: return !closedEarly.get()
                val sendResult = channel.trySend(item)
                return !sendResult.isClosed
            }

            override fun onClosed() {
                channel.close()
            }
        }

        val id = try {
            Bridge.nativeSubscribeLocalApi(method, path, body, callback)
        } catch (e: Throwable) {
            channel.close(e)
            throw e
        }

        subId.set(id)
        if (closedEarly.get() && subId.compareAndSet(id, 0L)) {
            Bridge.nativeUnsubscribeLocalApi(id)
        }

        return channel
    }
}