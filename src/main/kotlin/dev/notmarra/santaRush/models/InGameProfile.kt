package dev.notmarra.santaRush.models

import dev.notmarra.santaRush.enums.Teams
import java.util.UUID

data class InGameProfile(
    val uuid: UUID,
    val name: String,
    var team: Teams,
    var score: Int = 0,
    var carrying: Int = 0,
    var present_delivered: Int = 0,
    var grinch_killed: Int = 0,
    var deaths: Int = 0,
    var player_kills: Int = 0,
    var invulnerableUntil: Long = 0L,
    var statsSaved: Boolean = false
) {
    /** Vynuluje statistiky kola (pro další hru na stejném serveru). */
    fun resetRound() {
        score = 0
        carrying = 0
        present_delivered = 0
        grinch_killed = 0
        deaths = 0
        player_kills = 0
        invulnerableUntil = 0L
        statsSaved = false
    }
}
