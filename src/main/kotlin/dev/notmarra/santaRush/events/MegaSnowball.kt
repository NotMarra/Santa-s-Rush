package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.utils.Msg
import org.bukkit.Bukkit
import org.bukkit.FluidCollisionMode
import org.bukkit.GameMode
import org.bukkit.HeightMap
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.util.Vector
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * MEGA sněhová koule – odměna za sundání hráče / zabití Grincha.
 * Pravý klik: po několik sekund padá sníh kolem všech ostatních hráčů.
 */
class MegaSnowball(private val plugin: SantaRush) : Listener {
    private val key = NamespacedKey(plugin, "mega_snowball")
    private val config get() = plugin.configManager.config
    private val gm get() = plugin.gameManager

    private val running = HashMap<UUID, BukkitRunnable>()

    companion object {
        const val SLOT = 1 // 0 = sněhové koule, 8 = dárek
    }

    fun isMega(item: ItemStack?): Boolean =
        item != null && item.type == Material.SNOW_BLOCK &&
            item.itemMeta?.persistentDataContainer?.has(key, PersistentDataType.BYTE) == true

    private fun createItem(amount: Int = 1): ItemStack {
        val item = ItemStack(Material.SNOW_BLOCK, amount.coerceIn(1, 64))
        item.editMeta { meta ->
            meta.displayName(Msg.parse("<!italic><gradient:#7fdbff:#ffffff><bold>MEGA SNĚHOVÁ KOULE"))
            meta.lore(
                listOf(
                    Msg.parse("<!italic><#D9D0D0>Pravý klik vyvolá <aqua>sněhovou bouři"),
                    Msg.parse("<!italic><#D9D0D0>kolem všech ostatních hráčů.")
                )
            )
            meta.setEnchantmentGlintOverride(true)
            meta.persistentDataContainer.set(key, PersistentDataType.BYTE, 1)
        }
        return item
    }

    /** Přidá hráči mega kouli do slotu 2 (max [maxStack]). Vrací true, když se podařilo. */
    fun give(player: Player, reason: String): Boolean {
        if (!config.mega.enabled) return false
        val inv = player.inventory
        val current = inv.getItem(SLOT)
        when {
            current == null || current.type == Material.AIR -> inv.setItem(SLOT, createItem(1))
            isMega(current) -> {
                if (current.amount >= config.mega.maxStack) {
                    player.sendActionBar(Msg.parse("<#D9D0D0>Už nosíš maximum MEGA koulí."))
                    return false
                }
                current.amount += 1
                inv.setItem(SLOT, current)
            }
            else -> {
                val left = inv.addItem(createItem(1))
                if (left.isNotEmpty()) return false
            }
        }
        player.playSound(player.location, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.6f)
        player.sendMessage(Msg.prefixed("<aqua><bold>MEGA SNĚHOVÁ KOULE!</bold> <#D9D0D0>Získal jsi ji za $reason. <yellow>Pravý klik<#D9D0D0> ji použije."))
        return true
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onUse(e: PlayerInteractEvent) {
        if (e.hand != EquipmentSlot.HAND) return
        if (e.action != Action.RIGHT_CLICK_AIR && e.action != Action.RIGHT_CLICK_BLOCK) return
        if (!isMega(e.item)) return

        e.setUseItemInHand(Event.Result.DENY)
        e.setUseInteractedBlock(Event.Result.DENY)
        e.isCancelled = true

        val player = e.player
        val profile = gm.get(player)
        if (gm.status != Status.IN_GAME || profile == null || profile.team != Teams.PLAYER) return
        if (running.containsKey(player.uniqueId)) {
            player.sendActionBar(Msg.parse("<#D9D0D0>Tvoje bouře ještě běží."))
            return
        }
        if (gm.activePlayers().none { it.uniqueId != player.uniqueId }) {
            player.sendActionBar(Msg.parse("<#D9D0D0>Nemá kolem koho sněžit."))
            return
        }

        val stack = e.item ?: return
        stack.amount -= 1
        activate(player)
    }

    private fun activate(user: Player) {
        val cfg = config.mega
        gm.effects.megaActivate(user.location)
        Bukkit.broadcast(Msg.prefixed("<aqua><bold>${Msg.esc(user.name)}</bold> <#D9D0D0>vyvolal <aqua>sněhovou bouři<#D9D0D0>! Kryjte se!"))
        for (p in gm.activePlayers()) {
            if (p.uniqueId == user.uniqueId) continue
            p.playSound(p.location, Sound.ENTITY_WITHER_SPAWN, 0.4f, 1.8f)
        }

        val totalPulses = cfg.rainSeconds * 5
        val runnable = object : BukkitRunnable() {
            var pulses = 0
            override fun run() {
                if (pulses++ >= totalPulses || !user.isOnline || gm.status != Status.IN_GAME) {
                    cancel()
                    running.remove(user.uniqueId)
                    return
                }
                rainPulse(user)
            }
        }
        running[user.uniqueId] = runnable
        runnable.runTaskTimer(plugin, 0L, 4L)
    }

    private fun rainPulse(user: Player) {
        val cfg = config.mega
        val now = System.currentTimeMillis()
        val targets = gm.activePlayers().filter {
            it.uniqueId != user.uniqueId && it.gameMode == GameMode.ADVENTURE && !it.isDead &&
                it.world == user.world &&
                !(cfg.protectedPlayersIgnored && (gm.get(it)?.invulnerableUntil ?: 0L) > now) &&
                !(cfg.ignoreCovered && isCovered(it))
        }
        for (target in targets) {
            val world = target.world
            repeat(cfg.ballsPerPulse) {
                // rovnoměrně v kruhu kolem cíle
                val angle = Random.nextDouble(0.0, 2 * PI)
                val dist = Math.sqrt(Random.nextDouble()) * cfg.rainRadius
                val start = target.location.clone().add(cos(angle) * dist, 1.8, sin(angle) * dist)
                if (!start.block.isPassable) return@repeat

                // kam až nad hráčem je volno (stropy, stromy, budovy)
                val hit = world.rayTraceBlocks(start, Vector(0.0, 1.0, 0.0), 9.0, FluidCollisionMode.NEVER, true)
                val height = if (hit?.hitPosition != null) hit.hitPosition.y - start.y - 0.5 else 8.0
                if (height < 0.8) return@repeat

                val spawn = start.clone().add(0.0, height, 0.0)
                val velocity = Vector(Random.nextDouble(-0.04, 0.04), -0.9, Random.nextDouble(-0.04, 0.04))
                plugin.snowballs.spawnRain(spawn, velocity, user)
            }
            // sníh i kolem hráče pro atmosféru
            world.spawnParticle(org.bukkit.Particle.SNOWFLAKE, target.location.add(0.0, 3.0, 0.0), 12, cfg.rainRadius / 2, 1.0, cfg.rainRadius / 2, 0.0)
        }
    }

    /** Nad hlavou hráče je nějaký blok (střecha, strom, převis) => sníh ho nezasáhne. */
    private fun isCovered(player: Player): Boolean {
        val eye = player.eyeLocation
        val top = player.world.getHighestBlockYAt(eye.blockX, eye.blockZ, HeightMap.MOTION_BLOCKING)
        return top > eye.blockY
    }

    /** Konec hry / reset – všechny bouře zastavit. */
    fun stop() {
        running.values.forEach { it.cancel() }
        running.clear()
    }
}
