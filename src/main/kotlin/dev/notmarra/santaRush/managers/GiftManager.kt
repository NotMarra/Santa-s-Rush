package dev.notmarra.santaRush.managers

import com.destroystokyo.paper.profile.ProfileProperty
import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.utils.Msg
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.Transformation
import org.joml.AxisAngle4f
import org.joml.Vector3f
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

const val giftTexture = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvNWM4NmUzNjFlN2EzMzE5YzQyMGExNTg5MDNkZWRkY2E0YmEyYmNhMjU4NWM1YWVlYzQwYzgxOTVjNGJhOGEyMyJ9fX0="

/**
 * Dárky jsou ItemDisplay entity (ne dropnuté itemy) – rotují, levitují, svítí
 * a sbírají se na základě vzdálenosti, takže se nedají "ukrást" přes hopper apod.
 */
class GiftManager(private val plugin: SantaRush) {
    private class Gift(val display: ItemDisplay, val slot: Int?, val baseY: Double, val pickableAt: Int)

    private val config get() = plugin.configManager.config
    private val gm get() = plugin.gameManager

    private val gifts = mutableListOf<Gift>()
    private var task: BukkitTask? = null
    private var tickCount = 0
    private var spawnTimer = 0
    private var deliveryPool: List<Location> = emptyList()   // všechny body mapy
    private var deliveryLocs: List<Location> = emptyList()   // právě aktivní body
    private var rotateTimer = 0

    val headItem: ItemStack by lazy {
        val item = ItemStack(Material.PLAYER_HEAD)
        item.editMeta(SkullMeta::class.java) { meta ->
            val profile = Bukkit.createProfile(UUID.randomUUID(), null)
            profile.setProperty(ProfileProperty("textures", giftTexture))
            meta.playerProfile = profile
        }
        item
    }

    fun start() {
        stop()
        val world = arenaWorld() ?: return
        deliveryPool = deliveryPoints(world)
        deliveryLocs = pickActive(emptyList())
        rotateTimer = 0
        gm.effects.spawnMarkers(deliveryLocs)
        repeat(config.game.maxGiftsOnMap) { spawnSlotGift(silent = true) }
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick() }, 2L, 2L)
    }

    fun stop() {
        task?.cancel()
        task = null
        gifts.forEach { it.display.remove() }
        gifts.clear()
        spawnTimer = 0
    }

    private fun spawnSlotGift(silent: Boolean = false): Boolean {
        val world = arenaWorld() ?: return false
        val points = spawnPoints(world)
        val used = gifts.mapNotNull { it.slot }.toSet()
        val slot = points.indices.filter { it !in used }.randomOrNull() ?: return false
        val loc = points[slot].clone().add(0.0, 0.9, 0.0)
        gifts += createGift(loc, slot, 0)
        if (!silent) gm.effects.giftSpawn(loc)
        return true
    }

    private fun createGift(loc: Location, slot: Int?, pickableAt: Int): Gift {
        val display = loc.world.spawn(loc, ItemDisplay::class.java) { d ->
            d.setItemStack(headItem)
            d.isPersistent = false
            d.teleportDuration = 2
            d.isGlowing = true
            d.glowColorOverride = Color.fromRGB(255, 200, 0)
            d.transformation = Transformation(Vector3f(), AxisAngle4f(), Vector3f(0.75f), AxisAngle4f())
        }
        return Gift(display, slot, loc.y, pickableAt)
    }

    /** Hráč zemřel / odpojil se – dárky spadnou zpět do hry (loose gifts, bez slotu). */
    fun dropGifts(at: Location, count: Int) {
        val world = arenaWorld() ?: return
        val points = spawnPoints(world)
        val base = if (at.world != world || at.y < world.minHeight + 5) {
            points.randomOrNull() ?: return
        } else at
        repeat(count) {
            val a = Random.nextDouble(2 * PI)
            val l = base.clone().add(cos(a) * 0.7, 0.9, sin(a) * 0.7)
            gifts += createGift(l, null, tickCount + 15)
        }
    }

    // ---------- náhodné doručovací body ----------

    private fun activeCount(): Int {
        val want = gm.arena?.map?.activeDeliveryPoints ?: config.game.activeDeliveryPoints
        return want.coerceIn(1, deliveryPool.size.coerceAtLeast(1))
    }

    /** Vylosuje aktivní body; přednost mají ty, které předtím aktivní nebyly. */
    private fun pickActive(previous: List<Location>): List<Location> {
        val fresh = deliveryPool.filter { it !in previous }.shuffled()
        val rest = deliveryPool.filter { it in previous }.shuffled()
        return (fresh + rest).take(activeCount())
    }

    private fun rotateAll() {
        deliveryLocs = pickActive(deliveryLocs)
        gm.effects.spawnMarkers(deliveryLocs)
        Msg.broadcast("<yellow>Doručovací body se přesunuly! <#A08A8A>Sleduj nové značky.")
        for (p in gm.activePlayers()) p.playSound(p.location, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.2f)
    }

    /** Po doručení se použitý bod přesune na jiný (neaktivní) bod mapy. */
    private fun replaceDelivered(point: Location) {
        if (gm.arena?.map?.moveAfterDelivery == false) return
        val candidates = deliveryPool.filter { it !in deliveryLocs }
        if (candidates.isEmpty()) return
        val replacement = candidates.random()
        deliveryLocs = deliveryLocs.map { if (it == point) replacement else it }
        gm.effects.spawnMarkers(deliveryLocs)
    }

    private fun arenaWorld() = gm.arenaWorld()
        ?: Bukkit.getWorld(config.world)
        ?: gm.activePlayers().firstOrNull()?.world
        ?: Bukkit.getWorlds().firstOrNull()?.also {
            plugin.log.warn("Svět '${config.world}' nebyl nalezen. Používám fallback svět '${it.name}'.")
        }

    private fun spawnPoints(world: org.bukkit.World): List<Location> {
        val configured = gm.giftSpawnLocations()
        if (configured.isNotEmpty()) return configured
        val base = world.spawnLocation.clone().add(0.0, 0.5, 0.0)
        plugin.log.warn("Chybí giftsSpawn i spawnPoints. Používám fallback body okolo world spawn.")
        return List(8) { i ->
            val a = (2 * PI * i) / 8.0
            base.clone().add(cos(a) * 3.0, 0.0, sin(a) * 3.0)
        }
    }

    private fun deliveryPoints(world: org.bukkit.World): List<Location> {
        val configured = gm.deliveryLocations()
        if (configured.isNotEmpty()) return configured
        val fallback = spawnPoints(world).map { it.clone() }
        plugin.log.warn("Chybí deliveryPoints. Používám body gifts/spawn jako fallback doručovacích míst.")
        return fallback
    }

    private fun nearestDelivery(from: Location): Location? =
        deliveryLocs.asSequence()
            .filter { it.world == from.world }
            .minByOrNull { it.distanceSquared(from) }

    private fun nearestGift(from: Location): Location? =
        gifts.asSequence()
            .filter { tickCount >= it.pickableAt }
            .map { it.display.location }
            .filter { it.world == from.world }
            .minByOrNull { it.distanceSquared(from) }

    private fun tick() {
        tickCount++

        // animace: rotace + levitace
        val bob = sin(tickCount * 0.15) * 0.12
        for (g in gifts) {
            val l = g.display.location
            l.yaw = l.yaw + 14f
            l.y = g.baseY + bob
            g.display.teleport(l)
        }
        if (tickCount % 5 == 0) {
            for (g in gifts) {
                val l = g.display.location.add(0.0, 0.6, 0.0)
                l.world.spawnParticle(Particle.END_ROD, l, 2, 0.25, 0.25, 0.25, 0.01)
            }
        }

        val participants = gm.activePlayers()
        val maxCarry = config.game.maxCarry

        // sbírání
        val pr2 = config.game.pickupRadius * config.game.pickupRadius
        val iter = gifts.iterator()
        while (iter.hasNext()) {
            val g = iter.next()
            if (tickCount < g.pickableAt) continue
            val gl = g.display.location
            var taker: Player? = null
            for (p in participants) {
                if (p.isDead || p.world != gl.world) continue
                val pl = p.location
                val dx = pl.x - gl.x
                val dz = pl.z - gl.z
                val dy = (pl.y + 1.0) - gl.y
                if (dx * dx + dz * dz + dy * dy > pr2) continue
                val profile = gm.get(p) ?: continue
                if (profile.carrying >= maxCarry) {
                    if (tickCount % 10 == 0) p.sendActionBar(Msg.parse("<#e1254d>Máš plno! <#A08A8A>Nejdřív doruč dárky."))
                    continue
                }
                taker = p
                break
            }
            if (taker != null) {
                g.display.remove()
                iter.remove()
                gm.onGiftPickedUp(taker)
            }
        }

        // doručování
        val dr2 = config.game.deliveryRadius * config.game.deliveryRadius
        for (p in participants) {
            val profile = gm.get(p) ?: continue
            if (profile.carrying <= 0 || p.isDead) continue
            val pl = p.location
            val point = deliveryLocs.firstOrNull { d ->
                if (d.world != p.world) return@firstOrNull false
                val dx = pl.x - d.x
                val dz = pl.z - d.z
                dx * dx + dz * dz <= dr2 && abs(pl.y - d.y) <= 3.0
            } ?: continue
            gm.deliver(p, profile, point)
            replaceDelivered(point)
        }

        // doplňování dárků na mapu (1× za sekundu)
        if (tickCount % 10 == 0) {
            val rotate = gm.arena?.map?.deliveryRotateSeconds ?: config.game.deliveryRotateSeconds
            if (rotate > 0 && deliveryPool.size > deliveryLocs.size) {
                rotateTimer++
                if (rotateTimer >= rotate) {
                    rotateTimer = 0
                    rotateAll()
                }
            }

            val slotCount = gifts.count { it.slot != null }
            if (slotCount < config.game.maxGiftsOnMap) {
                spawnTimer++
                if (spawnTimer >= config.game.giftRespawnSeconds && spawnSlotGift()) spawnTimer = 0
            } else {
                spawnTimer = 0
            }

            for (p in participants) {
                if (p.isDead) continue
                val profile = gm.get(p) ?: continue
                val target = if (profile.carrying > 0) nearestDelivery(p.location) else nearestGift(p.location)
                if (target != null) {
                    p.compassTarget = target
                    val dist = p.location.distance(target).toInt()
                    val label = if (profile.carrying > 0) "<green>Odevzdej dárky" else "<yellow>Najdi dárek"
                    p.sendActionBar(
                        Msg.parse(
                            "$label <#A08A8A>→ <white>${target.blockX} ${target.blockY} ${target.blockZ} <#A08A8A>(<aqua>${dist}m<#A08A8A>)"
                        )
                    )
                }
            }
        }
    }
}
