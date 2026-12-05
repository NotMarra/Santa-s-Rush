package dev.notmarra.santaRush

import dev.notmarra.santaRush.events.JoinEvent
import dev.notmarra.santaRush.events.ServerReady
import dev.notmarra.santaRush.events.SnowballThrow
import dev.notmarra.santaRush.managers.GameManager
import dev.notmarra.santaRush.utils.SantaLogger
import dev.notmarra.santaRush.utils.config.ConfigManager
import org.bukkit.plugin.java.JavaPlugin

class SantaRush : JavaPlugin() {
    lateinit var configManager: ConfigManager
        private set
    lateinit var gameManager: GameManager
        private set


    val log = SantaLogger(this)

    override fun onEnable() {
        log.info("Initializing managers")
        configManager = ConfigManager(this)
        gameManager = GameManager(this)

        log.info("Initializing listeners")
        server.pluginManager.registerEvents(ServerReady(this), this)
        server.pluginManager.registerEvents(JoinEvent(this), this)
        server.pluginManager.registerEvents(SnowballThrow(this), this)
        log.info("Santa Rush is enabled and ready")
    }

    override fun onDisable() {
        log.info("Santa Rush is disabled")
    }
}
