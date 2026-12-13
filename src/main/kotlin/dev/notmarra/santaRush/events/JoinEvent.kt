package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent

class JoinEvent(private val plugin: SantaRush) : Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        event.joinMessage(null) // vlastní zprávu posílá GameManager
        plugin.gameManager.handleJoin(event.player)
    }
}
