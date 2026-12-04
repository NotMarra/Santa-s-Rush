package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.models.InGameProfile
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class GameManager(private val plugin: SantaRush) {
    private val config = plugin.configManager.config
    var players: ConcurrentHashMap<UUID, InGameProfile> = ConcurrentHashMap()
        private set
    var status: Status = Status.STARTING
    val maxPlayers: Int = Bukkit.getMaxPlayers()
    val spectators: Int
        get() = players.values.count { it.team == Teams.SPECTATOR }
    var timeToStart: Int = 60
    val timeToStartFull: Int = 10

    fun add(player: Player) {

        players.putIfAbsent(player.uniqueId, InGameProfile(player.uniqueId, player.name, if(status == Status.WAITING) Teams.PLAYER else Teams.SPECTATOR))
        plugin.log.debug("${player.name} added to cache")
    }

    fun remove(player: Player) {
        players.remove(player.uniqueId)

        plugin.log.debug("${player.name} removed from cache")
    }

    fun get(player: Player): InGameProfile? {
        return players[player.uniqueId]
    }

    fun save(player: Player) {
        // TODO save to db
        this.remove(player)

        plugin.log.debug("${player.name} saved into db and removed")
    }

    fun changeTeam(player: Player, team: Teams) {
        players[player.uniqueId]?.team = team
    }

    fun run() {
        status = Status.WAITING
        runWaitingPhase()
    }

    private fun checkPlayersCount() = players.values.count { it.team == Teams.PLAYER } >= 2

    private fun checkFullServer() {
        if (Bukkit.getOnlinePlayers().size == maxPlayers && timeToStart > timeToStartFull) {
            timeToStart = timeToStartFull
        }
    }

    private fun runWaitingPhase() {
        plugin.server.globalRegionScheduler.runAtFixedRate(plugin, { task ->
            if (timeToStart > 0 && checkPlayersCount()) timeToStart--
            if (timeToStart == 0) {
                task.cancel()
                status = Status.IN_GAME
                runInGamePhase()
                return@runAtFixedRate
            }
            checkFullServer()
        }, 1L, 20L)
    }

    private fun runInGamePhase() {
        teleportPlayersToArena()
    }

    private fun teleportPlayersToArena() {
        players.keys.forEach { uuid ->
            teleportToRandomSpawn(uuid)
        }
    }

    private fun teleportToRandomSpawn(uuid: UUID) {
        if (!players.containsKey(uuid)) return
        val player = Bukkit.getPlayer(uuid) ?: return
        val arenaWorld = Bukkit.getServer().getWorld(config.world) ?: return
        val position = config.spawnPoints.randomOrNull() ?: return

        player.teleport(position.toLocation(arenaWorld))
    }

}