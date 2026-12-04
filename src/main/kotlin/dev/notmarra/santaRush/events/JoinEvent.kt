package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent

class JoinEvent(private val plugin: SantaRush): Listener {
    private var config = plugin.configManager.config

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val world = Bukkit.getWorld(config.world) ?: return
        val player = event.player
        player.teleport(config.lobby.toLocation(world))
        plugin.gameManager.add(player)
    }
}