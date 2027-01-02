package com.github.kr328.clash.core.bridge

import androidx.annotation.Keep

@Keep
class LocalApiResponse(
    val status: Int,
    val body: ByteArray,
) {
    val isSuccessful: Boolean
        get() = status in 200..299

    val bodyText: String
        get() = body.decodeToString()
}

@Keep
interface LocalApiCallback {
    fun onEvent(status: Int, payload: ByteArray): Boolean
    fun onClosed()
}
