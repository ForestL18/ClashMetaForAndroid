package com.github.kr328.clash.service

import android.content.Context
import android.os.RemoteException
import com.github.kr328.clash.common.log.Log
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
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.remote.IClashManager
import com.github.kr328.clash.service.remote.IConnectionObserver
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.service.remote.IMemoryObserver
import com.github.kr328.clash.service.remote.ITrafficObserver
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.sendOverrideChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class ClashManager(private val context: Context) : IClashManager,
    CoroutineScope by CoroutineScope(Dispatchers.IO) {
    private val store = ServiceStore(context)
    private val nextSubscriptionId = AtomicLong(0L)
    private val subscriptions = ConcurrentHashMap<Long, Job>()

    override fun queryCoreVersion(): String {
        return Clash.queryCoreVersion()
    }

    override fun queryTunnelState(): TunnelState {
        return Clash.queryTunnelState()
    }

    override fun queryTraffic(): TrafficSnapshot {
        return Clash.queryTraffic()
    }

    override fun queryMemory(): MemoryInfo {
        return Clash.queryMemory()
    }

    override fun queryConnections(): ConnectionSnapshot {
        return Clash.queryConnections()
    }

    override fun closeConnection(id: String): Boolean {
        return Clash.closeConnection(id)
    }

    override fun closeAllConnections(): Boolean {
        return Clash.closeAllConnections()
    }

    override fun queryRules(): RuleList {
        return RuleList(Clash.queryRules())
    }

    override fun setRuleDisabled(index: Int, disabled: Boolean): Boolean {
        return Clash.setRuleDisabled(index, disabled)
    }

    override fun setRulesDisabled(patch: RuleDisablePatch): Boolean {
        return Clash.setRulesDisabled(patch.entries)
    }

    override fun queryProxyGroupNames(excludeNotSelectable: Boolean): List<String> {
        return Clash.queryGroupNames(excludeNotSelectable)
    }

    override fun queryProxyGroup(name: String, proxySort: ProxySort): ProxyGroup {
        return Clash.queryGroup(name, proxySort)
    }

    override fun queryProviders(): ProviderList {
        return ProviderList(Clash.queryProviders())
    }

    override fun queryOverride(slot: Clash.OverrideSlot): ConfigurationOverride {
        return Clash.queryOverride(slot)
    }

    override fun patchSelector(group: String, name: String): Boolean {
        return Clash.patchSelector(group, name).also {
            val current = store.activeProfile ?: return@also

            if (it) {
                SelectionDao().setSelected(Selection(current, group, name))
            } else {
                SelectionDao().removeSelected(current, group)
            }
        }
    }

    override fun unfixProxy(group: String): Boolean {
        return Clash.unfixProxy(group).also {
            val current = store.activeProfile ?: return@also
            if (it) {
                SelectionDao().removeSelected(current, group)
            }
        }
    }

    override fun patchOverride(slot: Clash.OverrideSlot, configuration: ConfigurationOverride) {
        Clash.patchOverride(slot, configuration)

        context.sendOverrideChanged()
    }

    override fun clearOverride(slot: Clash.OverrideSlot) {
        Clash.clearOverride(slot)
    }

    override suspend fun healthCheck(group: String) {
        Clash.healthCheck(group)
    }

    override suspend fun testProxyDelay(
        name: String,
        url: String,
        timeoutMs: Int,
        expectedStatus: String,
    ): Int {
        return Clash.testProxyDelay(name, url, timeoutMs, expectedStatus)
    }

    override suspend fun updateProvider(type: Provider.Type, name: String) {
        Clash.updateProvider(type, name)
    }

    override suspend fun healthCheckProvider(name: String) {
        Clash.healthCheckProvider(name)
    }

    override fun flushFakeIpCache(): Boolean {
        return Clash.flushFakeIpCache()
    }

    override fun flushDnsCache(): Boolean {
        return Clash.flushDnsCache()
    }

    override fun subscribeTraffic(observer: ITrafficObserver): Long {
        return registerSubscription(
            channelFactory = { Clash.subscribeTraffic() },
            deliver = { observer.onTraffic(it) },
        )
    }

    override fun subscribeMemory(observer: IMemoryObserver): Long {
        return registerSubscription(
            channelFactory = { Clash.subscribeMemory() },
            deliver = { observer.onMemory(it) },
        )
    }

    override fun subscribeConnections(intervalMs: Long, observer: IConnectionObserver): Long {
        return registerSubscription(
            channelFactory = { Clash.subscribeConnections(intervalMs) },
            deliver = { observer.onSnapshot(it) },
        )
    }

    override fun subscribeLogs(level: LogMessage.Level?, observer: ILogObserver): Long {
        return registerSubscription(
            channelFactory = { Clash.subscribeLogcat(level) },
            deliver = { observer.newItem(it) },
        )
    }

    override fun unsubscribe(subscriptionId: Long) {
        subscriptions.remove(subscriptionId)?.cancel()
    }

    private fun <T> registerSubscription(
        channelFactory: () -> ReceiveChannel<T>,
        deliver: (T) -> Unit,
    ): Long {
        val channel = channelFactory()
        val id = nextSubscriptionId.incrementAndGet()

        val job = launch {
            try {
                for (item in channel) {
                    deliver(item)
                }
            } catch (_: CancellationException) {
                // intended behavior
            } catch (e: RemoteException) {
                Log.d("Subscription $id remote observer disconnected: ${e.message}")
            } catch (e: Exception) {
                Log.w("Subscription $id crashed", e)
            } finally {
                subscriptions.remove(id)
                channel.cancel()
            }
        }

        subscriptions[id] = job
        if (!job.isActive) {
            subscriptions.remove(id, job)
        }
        return id
    }
}