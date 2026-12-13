package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.ServerLoadEvent

class ServerReady(private val plugin: SantaRush) : Listener {

    @EventHandler
    fun onServerLoad(event: ServerLoadEvent) {
        if (event.type == ServerLoadEvent.LoadType.STARTUP) {
            plugin.gameManager.run()
        }
    }
}
