package dev.notmarra.santaRush.models

import java.util.UUID

data class PlayerProfile(
    val uuid: UUID,
    val name: String,
    var wins: Int = 0,
    var lose: Int = 0,
    var games_played: Int = 0,
    var present_delivered: Int = 0,
    var grinch_killed: Int = 0
)
