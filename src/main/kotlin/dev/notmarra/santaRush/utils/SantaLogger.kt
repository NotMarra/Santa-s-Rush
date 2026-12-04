package dev.notmarra.santaRush.utils

import dev.notmarra.santaRush.SantaRush

class SantaLogger(private val plugin: SantaRush) {
    fun info(message: String?) {
        plugin.logger.info(message)
    }

    fun warn(message: String?) {
        plugin.logger.warning("[WARNING] $message")
    }

    fun severe(message: String?) {
        plugin.logger.severe("[ERROR] $message")
    }

    fun debug(message: String?) {
        if(plugin.configManager.config.debug) {
            plugin.logger.warning("[DEBUG] $message")
        }
    }
}