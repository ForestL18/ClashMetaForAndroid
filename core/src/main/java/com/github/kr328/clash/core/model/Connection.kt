package com.github.kr328.clash.core.model

import android.os.Parcel
import android.os.Parcelable
import com.github.kr328.clash.common.util.createListFromParcelSlice
import com.github.kr328.clash.common.util.writeToParcelSlice
import com.github.kr328.clash.core.util.Parcelizer
import kotlinx.serialization.Serializable

@Serializable
data class ConnectionItem(
    val id: String = "",
    val network: String = "",
    val type: String = "",
    val host: String = "",
    val sniffHost: String = "",
    val destinationIP: String = "",
    val destinationPort: Int = 0,
    val sourceIP: String = "",
    val sourcePort: Int = 0,
    val inboundIP: String = "",
    val inboundPort: Int = 0,
    val inboundName: String = "",
    val inboundUser: String = "",
    val uid: Long = 0L,
    val process: String = "",
    val processPath: String = "",
    val dnsMode: String = "",
    val remoteDestination: String = "",
    val rule: String = "",
    val rulePayload: String = "",
    val chains: List<String> = emptyList(),
    val providerChains: List<String> = emptyList(),
    val upload: Long = 0L,
    val download: Long = 0L,
    val start: Long = 0L,
) : Parcelable {
    override fun writeToParcel(parcel: Parcel, flags: Int) {
        Parcelizer.encodeToParcel(serializer(), parcel, this)
    }

    override fun describeContents(): Int {
        return 0
    }

    companion object CREATOR : Parcelable.Creator<ConnectionItem> {
        override fun createFromParcel(parcel: Parcel): ConnectionItem {
            return Parcelizer.decodeFromParcel(serializer(), parcel)
        }

        override fun newArray(size: Int): Array<ConnectionItem?> {
            return arrayOfNulls(size)
        }
    }
}

data class ConnectionSnapshot(
    val downloadTotal: Long = 0L,
    val uploadTotal: Long = 0L,
    val memory: Long = 0L,
    val connections: List<ConnectionItem> = emptyList(),
) : Parcelable {
    constructor(parcel: Parcel) : this(
        downloadTotal = parcel.readLong(),
        uploadTotal = parcel.readLong(),
        memory = parcel.readLong(),
        connections = ConnectionItem.createListFromParcelSlice(parcel, 0, 50),
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeLong(downloadTotal)
        parcel.writeLong(uploadTotal)
        parcel.writeLong(memory)
        connections.writeToParcelSlice(parcel, flags)
    }

    override fun describeContents(): Int {
        return 0
    }

    companion object CREATOR : Parcelable.Creator<ConnectionSnapshot> {
        override fun createFromParcel(parcel: Parcel): ConnectionSnapshot {
            return ConnectionSnapshot(parcel)
        }

        override fun newArray(size: Int): Array<ConnectionSnapshot?> {
            return arrayOfNulls(size)
        }
    }
}
