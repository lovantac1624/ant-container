package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Region(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)
