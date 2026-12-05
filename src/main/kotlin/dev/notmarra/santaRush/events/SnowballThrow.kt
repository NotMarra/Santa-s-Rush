package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Snowball
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.ProjectileHitEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Vector

class SnowballThrow(plugin: SantaRush): Listener {
    private val key = NamespacedKey(plugin, "damage_snowball")

    fun launch(shooter: Player) {
        shooter.launchProjectile(Snowball::class.java, null) { snowball ->
            snowball.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
        }
    }

    fun spawnAt(location: Location, direction: Vector, shooter: Player? = null) {
        location.world.spawn(location, Snowball::class.java) { snowball ->
            snowball.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
            snowball.shooter = shooter
            snowball.velocity = direction.normalize().multiply(1.5)
        }
    }

    @EventHandler
    fun onHit(event: ProjectileHitEvent) {
        val snowball = event.entity as? Snowball ?: return
        if (!snowball.persistentDataContainer.has(key, PersistentDataType.BYTE)) return

        val victim = event.hitEntity as? LivingEntity ?: return
        val shooter = snowball.shooter as? LivingEntity ?: return

        val source = DamageSource.builder(DamageType.THROWN)
            .withDirectEntity(snowball)
            .apply { if (shooter != null) withCausingEntity(shooter) }
            .build()

        victim.damage(4.0, source)
    }

    fun createSnowball(amount: Int = 1): ItemStack {
        val item = ItemStack(Material.SNOWBALL, 1)
        item.editMeta { meta ->
            meta.displayName(
                Component.text("Sněhová koule", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false)
            )
            meta.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
        }
        return item
    }

    fun giveSnowball(player: Player, amount: Int = 1) {
        val leftover = player.inventory.addItem(createSnowball(amount))
        leftover.values.forEach { player.world.dropItem(player.location, it) }
    }

    @EventHandler(ignoreCancelled = true)
    fun onLaunch(event: ProjectileLaunchEvent) {
        val snowball = event.entity as? Snowball ?: return
        if(!snowball.persistentDataContainer.has(key, PersistentDataType.BYTE)) return
        snowball.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
    }
}