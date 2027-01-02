package com.github.kr328.clash.service.remote

import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.ConnectionSnapshot
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.MemoryInfo
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProviderList
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RuleDisablePatch
import com.github.kr328.clash.core.model.RuleList
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.kaidl.BinderInterface

@BinderInterface
interface IClashManager {
    fun queryCoreVersion(): String
    fun queryTunnelState(): TunnelState
    fun queryTraffic(): TrafficSnapshot
    fun queryMemory(): MemoryInfo
    fun queryConnections(): ConnectionSnapshot
    fun closeConnection(id: String): Boolean
    fun closeAllConnections(): Boolean

    fun queryRules(): RuleList
    fun setRuleDisabled(index: Int, disabled: Boolean): Boolean
    fun setRulesDisabled(patch: RuleDisablePatch): Boolean

    fun queryProxyGroupNames(excludeNotSelectable: Boolean): List<String>
    fun queryProxyGroup(name: String, proxySort: ProxySort): ProxyGroup
    fun queryProviders(): ProviderList

    fun patchSelector(group: String, name: String): Boolean
    fun unfixProxy(group: String): Boolean

    suspend fun healthCheck(group: String)
    suspend fun testProxyDelay(name: String, url: String, timeoutMs: Int, expectedStatus: String): Int
    suspend fun updateProvider(type: Provider.Type, name: String)
    suspend fun healthCheckProvider(name: String)

    fun flushFakeIpCache(): Boolean
    fun flushDnsCache(): Boolean

    fun queryOverride(slot: Clash.OverrideSlot): ConfigurationOverride
    fun patchOverride(slot: Clash.OverrideSlot, configuration: ConfigurationOverride)
    fun clearOverride(slot: Clash.OverrideSlot)

    fun subscribeTraffic(observer: ITrafficObserver): Long
    fun subscribeMemory(observer: IMemoryObserver): Long
    fun subscribeConnections(intervalMs: Long, observer: IConnectionObserver): Long
    fun subscribeLogs(level: LogMessage.Level?, observer: ILogObserver): Long
    fun unsubscribe(subscriptionId: Long)
}