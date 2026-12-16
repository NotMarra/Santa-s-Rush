package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.utils.Msg
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.FireworkEffect
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.entity.Display
import org.bukkit.entity.Entity
import org.bukkit.entity.Firework
import org.bukkit.entity.Player
import org.bukkit.entity.Snowball
import org.bukkit.entity.TextDisplay
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Všechny particle / zvuky / ozdoby na jednom místě. */
class EffectManager(private val plugin: SantaRush) {
    private var ambientTask: BukkitTask? = null
    private var angle = 0.0
    private val markers = mutableListOf<Entity>()
    private var ringCenters: List<Location> = emptyList()

    private val red = Particle.DustOptions(Color.fromRGB(220, 30, 30), 1.3f)
    private val green = Particle.DustOptions(Color.fromRGB(30, 170, 60), 1.3f)

    fun start() {
        stop()
        ambientTask = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tickAmbient() }, 10L, 5L)
    }

    fun stop() {
        ambientTask?.cancel()
        ambientTask = null
        clearMarkers()
    }

    private fun tickAmbient() {
        // sněžení jen pro samotného hráče (šetří výkon i packety)
        for (p in Bukkit.getOnlinePlayers()) {
            p.spawnParticle(Particle.SNOWFLAKE, p.location.add(0.0, 2.0, 0.0), 6, 5.0, 2.0, 5.0, 0.0)
        }
        if (plugin.gameManager.status != Status.IN_GAME) return

        angle += 0.35
        val steps = 16
        for (center in ringCenters) {
            val w = center.world ?: continue
            for (i in 0 until steps) {
                val a = angle + i * (2 * PI / steps)
                w.spawnParticle(
                    Particle.DUST,
                    center.x + cos(a) * 1.6, center.y + 0.15, center.z + sin(a) * 1.6,
                    1, 0.0, 0.0, 0.0, 0.0,
                    if (i % 2 == 0) red else green
                )
            }
            w.spawnParticle(Particle.END_ROD, center.x, center.y + 0.3, center.z, 1, 0.3, 0.1, 0.3, 0.02)
        }
    }

    // ---------- doručovací body ----------

    fun spawnMarkers(points: List<Location>) {
        clearMarkers()
        ringCenters = points
        for (loc in points) {
            val w = loc.world ?: continue
            val text = w.spawn(loc.clone().add(0.0, 2.3, 0.0), TextDisplay::class.java) { d ->
                d.text(Msg.parse("<gradient:#ee4c3c:#e1254d:#2ecc71><bold>❄ Doručovací bod ❄</bold></gradient>\n<#A08A8A>Sem odnes dárky"))
                d.billboard = Display.Billboard.CENTER
                d.isShadowed = true
                d.backgroundColor = Color.fromARGB(0, 0, 0, 0)
                d.isPersistent = false
            }
            markers += text
        }
    }

    fun clearMarkers() {
        markers.forEach { it.remove() }
        markers.clear()
        ringCenters = emptyList()
    }

    // ---------- jednorázové efekty ----------

    fun giftSpawn(loc: Location) {
        val w = loc.world ?: return
        w.spawnParticle(Particle.FIREWORK, loc, 15, 0.2, 0.3, 0.2, 0.05)
        w.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.5f)
    }

    fun pickupEffect(loc: Location) {
        val w = loc.world ?: return
        w.spawnParticle(Particle.HAPPY_VILLAGER, loc.clone().add(0.0, 1.0, 0.0), 12, 0.4, 0.5, 0.4, 0.0)
    }

    fun deliveryEffect(at: Location, player: Player) {
        val w = at.world ?: return
        val up = at.clone().add(0.0, 1.0, 0.0)
        w.spawnParticle(Particle.FIREWORK, up, 40, 0.4, 0.6, 0.4, 0.15)
        w.spawnParticle(Particle.HAPPY_VILLAGER, up, 20, 0.8, 0.5, 0.8, 0.0)
        w.playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f)
        player.playSound(player.location, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f)
    }

    fun deathEffect(loc: Location) {
        val w = loc.world ?: return
        val up = loc.clone().add(0.0, 1.0, 0.0)
        w.spawnParticle(Particle.CLOUD, up, 25, 0.3, 0.5, 0.3, 0.05)
        w.spawnParticle(Particle.SOUL, up, 10, 0.3, 0.5, 0.3, 0.02)
        w.playSound(loc, Sound.ENTITY_PLAYER_HURT, 1f, 0.8f)
    }

    fun snowballHit(loc: Location) {
        val w = loc.world ?: return
        w.spawnParticle(Particle.SNOWFLAKE, loc, 15, 0.2, 0.2, 0.2, 0.05)
        w.spawnParticle(Particle.ITEM_SNOWBALL, loc, 8, 0.15, 0.15, 0.15, 0.02)
        w.playSound(loc, Sound.BLOCK_SNOW_BREAK, 1f, 1.2f)
    }

    /** Lehký efekt pro kapku deště (jich je hodně, tak bez zvuku). */
    fun rainHit(loc: Location) {
        loc.world?.spawnParticle(Particle.SNOWFLAKE, loc, 5, 0.1, 0.1, 0.1, 0.03)
    }

    fun megaActivate(loc: Location) {
        val w = loc.world ?: return
        val up = loc.clone().add(0.0, 1.0, 0.0)
        w.spawnParticle(Particle.SNOWFLAKE, up, 80, 0.6, 0.8, 0.6, 0.15)
        w.spawnParticle(Particle.END_ROD, up, 25, 0.5, 0.8, 0.5, 0.08)
        w.playSound(loc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f)
        w.playSound(loc, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f)
    }

    fun grinchDeathEffect(loc: Location) {
        val w = loc.world ?: return
        val up = loc.clone().add(0.0, 1.0, 0.0)
        w.spawnParticle(Particle.EXPLOSION, up, 3, 0.5, 0.5, 0.5, 0.0)
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, up, 60, 0.4, 0.8, 0.4, 0.5)
        w.spawnParticle(Particle.HAPPY_VILLAGER, up, 30, 0.8, 0.8, 0.8, 0.0)
        w.playSound(loc, Sound.ENTITY_ZOMBIE_VILLAGER_CURE, 1.2f, 1f)
    }

    /** Stopa za sněhovou koulí. */
    fun trail(snowball: Snowball) {
        object : BukkitRunnable() {
            var ticks = 0
            override fun run() {
                if (!snowball.isValid || ticks++ > 100) {
                    cancel()
                    return
                }
                snowball.world.spawnParticle(Particle.SNOWFLAKE, snowball.location, 2, 0.05, 0.05, 0.05, 0.0)
            }
        }.runTaskTimer(plugin, 0L, 1L)
    }

    /** Ohňostroj kolem vítězů na konci hry. */
    fun celebrate(targets: List<Player>, seconds: Int) {
        if (targets.isEmpty()) return
        object : BukkitRunnable() {
            var n = 0
            override fun run() {
                if (n++ >= seconds * 2) {
                    cancel()
                    return
                }
                for (p in targets) {
                    if (!p.isOnline) continue
                    val loc = p.location.add(Random.nextDouble(-3.0, 3.0), 0.0, Random.nextDouble(-3.0, 3.0))
                    shootFirework(loc)
                }
            }
        }.runTaskTimer(plugin, 0L, 10L)
    }

    private fun shootFirework(loc: Location) {
        val w = loc.world ?: return
        w.spawn(loc, Firework::class.java) { fw ->
            val meta = fw.fireworkMeta
            meta.addEffect(
                FireworkEffect.builder()
                    .with(FireworkEffect.Type.values().random())
                    .withColor(Color.RED, Color.GREEN, Color.WHITE)
                    .withFade(Color.YELLOW)
                    .flicker(true)
                    .trail(true)
                    .build()
            )
            meta.power = 1
            fw.fireworkMeta = meta
            fw.isPersistent = false
        }
    }
}
