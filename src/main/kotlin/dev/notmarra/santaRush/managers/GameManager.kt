package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.models.InGameProfile
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class GameManager(private val plugin: SantaRush) {
    var cache: ConcurrentHashMap<UUID, InGameProfile> = ConcurrentHashMap()
        private set

    init {
        // TODO do stuff in init
    }

    fun add(player: Player) {
        cache.putIfAbsent(player.uniqueId, InGameProfile(player.uniqueId, player.name))

        plugin.log.debug("${player.name} added to cache")
    }

    fun remove(player: Player) {
        cache.remove(player.uniqueId)

        plugin.log.debug("${player.name} removed from cache")
    }

    fun get(player: Player): InGameProfile? {
        return cache[player.uniqueId]
    }

    fun save(player: Player) {
        // TODO save to db
        this.remove(player)

        plugin.log.debug("${player.name} saved into db and removed")
    }

}