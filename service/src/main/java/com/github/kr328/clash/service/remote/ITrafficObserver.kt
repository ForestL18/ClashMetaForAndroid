package com.github.kr328.clash.service.remote

import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.kaidl.BinderInterface

@BinderInterface
interface ITrafficObserver {
    fun onTraffic(snapshot: TrafficSnapshot)
}
