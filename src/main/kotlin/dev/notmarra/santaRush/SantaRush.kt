package dev.notmarra.santaRush

import dev.notmarra.santaRush.managers.GameManager
import dev.notmarra.santaRush.utils.SantaLogger
import org.bukkit.plugin.java.JavaPlugin

class SantaRush : JavaPlugin() {
    lateinit var gameManager: GameManager
        private set

    val log = SantaLogger(this)

    override fun onEnable() {
        gameManager = GameManager(this)

        log.info("Santa Rush is enabled and ready")
    }

    override fun onDisable() {
        log.info("Santa Rush is disabled")
    }
}
