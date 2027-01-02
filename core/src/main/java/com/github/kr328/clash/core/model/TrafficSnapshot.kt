package com.github.kr328.clash.core.model

import android.os.Parcel
import android.os.Parcelable
import com.github.kr328.clash.core.util.Parcelizer
import kotlinx.serialization.Serializable

@Serializable
data class TrafficSnapshot(
    val up: Long = 0L,
    val down: Long = 0L,
    val upTotal: Long = 0L,
    val downTotal: Long = 0L,
) : Parcelable {
    val totalBytes: Long
        get() = upTotal + downTotal

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        Parcelizer.encodeToParcel(serializer(), parcel, this)
    }

    override fun describeContents(): Int {
        return 0
    }

    companion object CREATOR : Parcelable.Creator<TrafficSnapshot> {
        override fun createFromParcel(parcel: Parcel): TrafficSnapshot {
            return Parcelizer.decodeFromParcel(serializer(), parcel)
        }

        override fun newArray(size: Int): Array<TrafficSnapshot?> {
            return arrayOfNulls(size)
        }
    }
}
