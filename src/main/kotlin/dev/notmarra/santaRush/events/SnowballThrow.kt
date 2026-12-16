package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.utils.Msg
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.entity.Snowball
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.ProjectileHitEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Vector

/**
 * Sněhové koule. Škoda se nastavuje v GameListener (EntityDamageEvent), tady se jen
 * označují projektily, hází se efekty a doplňuje zásoba.
 */
class SnowballThrow(private val plugin: SantaRush) : Listener {
    private val key = NamespacedKey(plugin, "damage_snowball")
    private val rainKey = NamespacedKey(plugin, "rain_snowball")
    private val config get() = plugin.configManager.config

    fun isMarked(snowball: Snowball): Boolean =
        snowball.persistentDataContainer.has(key, PersistentDataType.BYTE)

    /** Koule z deště od MEGA koule (má i běžnou značku, takže projde stejnou logikou zásahů). */
    fun isRain(snowball: Snowball): Boolean =
        snowball.persistentDataContainer.has(rainKey, PersistentDataType.BYTE)

    fun spawnRain(location: Location, velocity: Vector, shooter: Player) {
        location.world.spawn(location, Snowball::class.java) { s ->
            s.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
            s.persistentDataContainer.set(rainKey, PersistentDataType.BYTE, 1)
            s.shooter = shooter
            s.velocity = velocity
        }
    }

    fun launch(shooter: Player) {
        shooter.launchProjectile(Snowball::class.java, null) { snowball ->
            snowball.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
        }
    }

    fun spawnAt(location: Location, direction: Vector, shooter: Player? = null) {
        val snowball = location.world.spawn(location, Snowball::class.java) { s ->
            s.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
            s.shooter = shooter
            s.velocity = direction.clone().normalize().multiply(1.5)
        }
        plugin.gameManager.effects.trail(snowball)
    }

    fun createSnowball(amount: Int = 1): ItemStack {
        val item = ItemStack(Material.SNOWBALL, amount.coerceIn(1, 16))
        item.editMeta { meta ->
            meta.displayName(Msg.parse("<!italic><aqua>Sněhová koule"))
            meta.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
        }
        return item
    }

    fun giveSnowball(player: Player, amount: Int = 1) {
        val leftover = player.inventory.addItem(createSnowball(amount))
        leftover.values.forEach { player.world.dropItem(player.location, it) }
    }

    /** Doplní hráci +1 kouli do slotu 1 (max [snowballMax]). */
    fun refill(player: Player) {
        val max = config.game.snowballMax.coerceIn(1, 16)
        val inv = player.inventory
        val current = inv.getItem(0)
        val amount = if (current?.type == Material.SNOWBALL) current.amount else 0
        if (amount < max) inv.setItem(0, createSnowball(amount + 1))
    }

    @EventHandler(ignoreCancelled = true)
    fun onLaunch(event: ProjectileLaunchEvent) {
        val snowball = event.entity as? Snowball ?: return
        val shooter = snowball.shooter as? Player ?: return

        val gm = plugin.gameManager
        val profile = gm.get(shooter)
        if (gm.status != Status.IN_GAME || profile == null || profile.team != Teams.PLAYER) {
            event.isCancelled = true
            return
        }
        if (isRain(snowball)) return
        snowball.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
        gm.effects.trail(snowball)
    }

    @EventHandler
    fun onHit(event: ProjectileHitEvent) {
        val snowball = event.entity as? Snowball ?: return
        if (!isMarked(snowball)) return
        if (isRain(snowball)) plugin.gameManager.effects.rainHit(snowball.location)
        else plugin.gameManager.effects.snowballHit(snowball.location)
    }
}
