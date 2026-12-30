package com.github.premnirmal.ticker.network.data

import com.github.premnirmal.shared.CommonParcelable
import com.github.premnirmal.shared.CommonParcelize
import kotlinx.serialization.Serializable

@CommonParcelize
@Serializable
data class Properties(
    val symbol: String,
    var notes: String = "",
    var displayname: String = "",
    var alertAbove: Float = 0.0f,
    var alertBelow: Float = 0.0f,
    var id: Long? = null,
    /** Daily rise, in percent from the previous close, to alert on. 0 means no alert. */
    var alertAbovePercent: Float = 0.0f,
    /** Daily fall, as a positive percentage of the previous close, to alert on. 0 means no alert. */
    var alertBelowPercent: Float = 0.0f
) : CommonParcelable {
    fun isEmpty(): Boolean = this.notes.isNotEmpty() || this.alertAbove > 0.0f || this.alertBelow > 0.0f ||
        this.alertAbovePercent > 0.0f || this.alertBelowPercent > 0.0f
}
