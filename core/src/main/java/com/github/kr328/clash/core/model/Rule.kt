package com.github.kr328.clash.core.model

import android.os.Parcel
import android.os.Parcelable
import com.github.kr328.clash.common.util.createListFromParcelSlice
import com.github.kr328.clash.common.util.writeToParcelSlice
import com.github.kr328.clash.core.util.Parcelizer
import kotlinx.serialization.Serializable

@Serializable
data class RuleInfo(
    val index: Int = 0,
    val type: String = "",
    val payload: String = "",
    val proxy: String = "",
    val size: Int = -1,
    val disabled: Boolean = false,
    val hitCount: Long = 0L,
    val hitAt: Long = 0L,
    val missCount: Long = 0L,
    val missAt: Long = 0L,
) : Parcelable {
    override fun writeToParcel(parcel: Parcel, flags: Int) {
        Parcelizer.encodeToParcel(serializer(), parcel, this)
    }

    override fun describeContents(): Int {
        return 0
    }

    companion object CREATOR : Parcelable.Creator<RuleInfo> {
        override fun createFromParcel(parcel: Parcel): RuleInfo {
            return Parcelizer.decodeFromParcel(serializer(), parcel)
        }

        override fun newArray(size: Int): Array<RuleInfo?> {
            return arrayOfNulls(size)
        }
    }
}

class RuleList(data: List<RuleInfo>) : List<RuleInfo> by data, Parcelable {
    constructor(parcel: Parcel) : this(RuleInfo.createListFromParcelSlice(parcel, 0, 100))

    override fun describeContents(): Int {
        return 0
    }

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        writeToParcelSlice(parcel, flags)
    }

    companion object CREATOR : Parcelable.Creator<RuleList> {
        override fun createFromParcel(parcel: Parcel): RuleList {
            return RuleList(parcel)
        }

        override fun newArray(size: Int): Array<RuleList?> {
            return arrayOfNulls(size)
        }
    }
}

@Serializable
data class RuleDisablePatch(
    val entries: Map<Int, Boolean>,
) : Parcelable {
    override fun writeToParcel(parcel: Parcel, flags: Int) {
        Parcelizer.encodeToParcel(serializer(), parcel, this)
    }

    override fun describeContents(): Int {
        return 0
    }

    companion object CREATOR : Parcelable.Creator<RuleDisablePatch> {
        override fun createFromParcel(parcel: Parcel): RuleDisablePatch {
            return Parcelizer.decodeFromParcel(serializer(), parcel)
        }

        override fun newArray(size: Int): Array<RuleDisablePatch?> {
            return arrayOfNulls(size)
        }
    }
}
