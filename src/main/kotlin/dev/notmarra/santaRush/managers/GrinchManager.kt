package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.utils.Msg
import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.entity.Zombie
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.scheduler.BukkitTask
import org.bukkit.World
import java.util.UUID

/** Grinch = vylepšený zombík (zelená kožená zbroj, větší, rychlejší) + boss bar s HP. */
class GrinchManager(private val plugin: SantaRush) {
    private val config get() = plugin.configManager.config
    private val gm get() = plugin.gameManager

    private var grinch: Zombie? = null
    private var task: BukkitTask? = null
    private var respawnIn = 0
    private var tickCount = 0
    private var lastDamager: UUID? = null

    private val bar = BossBar.bossBar(Component.text("Grinch"), 1f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS)
    private val dust = Particle.DustOptions(Color.fromRGB(60, 180, 60), 1.4f)

    fun isGrinch(entity: Entity): Boolean = grinch?.uniqueId == entity.uniqueId
    fun location(): Location? = grinch?.takeIf { !it.isDead }?.location
    fun recordDamage(player: Player) { lastDamager = player.uniqueId }

    fun takeLastDamager(): Player? {
        val id = lastDamager
        lastDamager = null
        return id?.let { Bukkit.getPlayer(it) }
    }

    fun start() {
        stop()
        if (!config.grinch.enabled) return
        respawnIn = config.grinch.firstSpawnSeconds
        tickCount = 0
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick() }, 5L, 5L)
    }

    fun stop() {
        task?.cancel()
        task = null
        grinch?.remove()
        grinch = null
        lastDamager = null
        Bukkit.getOnlinePlayers().forEach { it.hideBossBar(bar) }
    }

    /** Volá GameManager po smrti Grinche. */
    fun scheduleRespawn() {
        grinch = null
        respawnIn = config.grinch.respawnSeconds
    }

    fun statusLine(): String {
        val g = grinch
        return when {
            !config.grinch.enabled -> "<#A08A8A>vypnutý"
            g != null && !g.isDead -> "<green>${(g.health / config.grinch.health * 100).toInt().coerceIn(0, 100)}% HP"
            else -> "<#e1254d>zpět za ${respawnIn}s"
        }
    }

    private fun tick() {
        tickCount++
        val oncePerSecond = tickCount % 4 == 0
        val g = grinch

        if (g == null || g.isDead || !g.isValid) {
            if (g != null) { // zmizel nestandardně (unload chunku apod.)
                g.remove()
                grinch = null
                respawnIn = 3
            }
            if (oncePerSecond) {
                if (respawnIn > 0) respawnIn--
                if (respawnIn <= 0) spawn()
                updateBar(null)
                showBar()
            }
            return
        }

        // aura
        g.world.spawnParticle(Particle.DUST, g.location.add(0.0, 1.2, 0.0), 4, 0.4, 0.7, 0.4, 0.0, dust)
        if (tickCount % 4 == 0) g.world.spawnParticle(Particle.ANGRY_VILLAGER, g.location.add(0.0, 2.6, 0.0), 1, 0.2, 0.1, 0.2, 0.0)

        if (oncePerSecond) {
            retarget(g)
            updateBar(g)
            showBar()
        }
    }

    private fun retarget(g: Zombie) {
        val now = System.currentTimeMillis()
        val targets = gm.activePlayers().filter {
            it.gameMode == GameMode.ADVENTURE && !it.isDead && it.world == g.world &&
                (gm.get(it)?.invulnerableUntil ?: 0L) < now
        }
        g.target = targets.minByOrNull { it.location.distanceSquared(g.location) }

        for (p in targets) {
            val d = p.location.distance(g.location)
            if (d <= 12.0) {
                p.sendActionBar(Msg.parse("<#e1254d><bold>⚠ Grinch je blízko! <#A08A8A>(${d.toInt()} m)"))
                p.playSound(p.location, Sound.ENTITY_ZOMBIE_VILLAGER_AMBIENT, 0.6f, 0.6f)
            }
        }
    }

    private fun updateBar(g: Zombie?) {
        if (g != null) {
            bar.name(Msg.parse("<green><bold>GRINCH</bold> <#A08A8A>- <white>${g.health.toInt()} HP"))
            bar.progress((g.health / config.grinch.health).toFloat().coerceIn(0f, 1f))
            bar.color(BossBar.Color.GREEN)
        } else {
            val total = config.grinch.respawnSeconds.coerceAtLeast(1)
            bar.name(Msg.parse("<#e1254d>Grinch se vrátí za <white>${respawnIn}s"))
            bar.progress((1f - respawnIn.toFloat() / total).coerceIn(0f, 1f))
            bar.color(BossBar.Color.RED)
        }
    }

    private fun showBar() {
        Bukkit.getOnlinePlayers().forEach { it.showBossBar(bar) }
    }

    private fun spawn() {
        val world = arenaWorld() ?: return
        val positions = spawnPoints(world)

        // spawn co nejdál od hráčů
        val others = gm.activePlayers().filter { it.world == world }.map { it.location }
        val loc = if (others.isEmpty()) positions.random()
        else positions.maxByOrNull { s -> others.minOf { it.distanceSquared(s) } } ?: positions.random()

        val cfg = config.grinch
        grinch = world.spawn(loc, Zombie::class.java) { z ->
            z.isBaby = false
            z.customName(Msg.parse("<green><bold>Grinch"))
            z.isCustomNameVisible = true
            z.removeWhenFarAway = false
            z.isPersistent = false
            z.canPickupItems = false

            z.getAttribute(Attribute.MAX_HEALTH)?.baseValue = cfg.health
            z.health = cfg.health
            z.getAttribute(Attribute.MOVEMENT_SPEED)?.baseValue = cfg.speed
            z.getAttribute(Attribute.ATTACK_DAMAGE)?.baseValue = cfg.damage
            z.getAttribute(Attribute.FOLLOW_RANGE)?.baseValue = 128.0
            z.getAttribute(Attribute.SCALE)?.baseValue = cfg.scale
            z.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = 0.5

            z.equipment?.let { eq ->
                eq.setHelmet(leather(Material.LEATHER_HELMET))
                eq.setChestplate(leather(Material.LEATHER_CHESTPLATE))
                eq.setLeggings(leather(Material.LEATHER_LEGGINGS))
                eq.setBoots(leather(Material.LEATHER_BOOTS))
                for (slot in listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
                    eq.setDropChance(slot, 0f)
                }
            }
        }
        lastDamager = null
        Bukkit.broadcast(Msg.prefixed("<green><bold>Grinch</bold> <#A08A8A>se objevil na mapě! <#e1254d>Zastav ho sněhovými koulemi!"))
        Bukkit.getOnlinePlayers().forEach { it.playSound(it.location, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 0.8f) }
        plugin.log.debug("Grinch spawned at $loc")
    }

    private fun arenaWorld() = Bukkit.getWorld(config.world)
        ?: gm.activePlayers().firstOrNull()?.world
        ?: Bukkit.getWorlds().firstOrNull()?.also {
            plugin.log.warn("Svět '${config.world}' nebyl nalezen. Používám fallback svět '${it.name}'.")
        }

    private fun spawnPoints(world: World): List<Location> {
        val configured = config.grinch.spawnPoints.ifEmpty { config.spawnPoints }.map { it.toLocation(world) }
        if (configured.isNotEmpty()) return configured
        plugin.log.warn("Chybí grinch.spawnPoints i spawnPoints. Používám world spawn.")
        return listOf(world.spawnLocation)
    }

    private fun leather(material: Material): ItemStack {
        val item = ItemStack(material)
        item.editMeta(LeatherArmorMeta::class.java) { it.setColor(Color.fromRGB(0x3E, 0x9B, 0x3E)); it.isUnbreakable = true }
        return item
    }
}
