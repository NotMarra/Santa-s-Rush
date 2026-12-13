package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent

class QuitEvent(private val plugin: SantaRush) : Listener {

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        event.quitMessage(null)
        plugin.gameManager.handleQuit(event.player)
    }
}
