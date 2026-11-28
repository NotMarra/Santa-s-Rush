package dev.notmarra.santaRush.models

import dev.notmarra.santaRush.enums.Teams
import java.util.UUID

data class InGameProfile(
    val uuid: UUID,
    val name: String,
    var team: Teams,
    var present_delivered: Int = 0,
    var grinch_killed: Int = 0
)
