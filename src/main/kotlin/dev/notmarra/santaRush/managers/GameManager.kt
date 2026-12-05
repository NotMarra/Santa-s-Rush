package dev.notmarra.santaRush.managers

import com.destroystokyo.paper.profile.ProfileProperty
import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.models.InGameProfile
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

const val giftTexture = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWM4NmUzNjFlN2EzMzE5YzQyMGExNTg5MDNkZWRkY2E0YmEyYmNhMjU4NWM1YWVlYzQwYzgxOTVjNGJhOGEyMyJ9fX0="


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

    fun changeTeam(player: Player) {
        if(players[player.uniqueId]?.team == Teams.SPECTATOR) {
            changeTeam(player, Teams.PLAYER)
        } else {
            changeTeam(player, Teams.SPECTATOR)
        }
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

    private fun spawnGift() {
        val arenaWorld = Bukkit.getServer().getWorld(config.world) ?: return
        val position = config.giftsSpawn.randomOrNull() ?: return
        val location = position.toLocation(arenaWorld)
        val giftItem = ItemStack(Material.PLAYER_HEAD)
        giftItem.editMeta(SkullMeta::class.java) { meta ->
            val profile = Bukkit.createProfile(UUID.randomUUID(), null)
            profile.setProperty(ProfileProperty("textures", giftTexture))
            meta.playerProfile = profile
        }
        val dropped = arenaWorld.dropItem(location, giftItem)
        plugin.log.debug("${dropped.name} dropped at location ${dropped.location}")
    }
}