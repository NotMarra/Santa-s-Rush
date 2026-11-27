package dev.notmarra.santaRush.models

import java.util.UUID

data class InGameProfile(
    val uuid: UUID,
    val name: String,
    var present_delivered: Int = 0,
    var grinch_killed: Int = 0
)
