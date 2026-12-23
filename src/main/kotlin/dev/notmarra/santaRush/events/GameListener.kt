package dev.notmarra.santaRush.events

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.utils.Msg
import io.papermc.paper.chat.ChatRenderer
import io.papermc.paper.event.player.AsyncChatEvent
import org.bukkit.GameMode
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Hanging
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Snowball
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockFadeEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.CreatureSpawnEvent
import org.bukkit.event.hanging.HangingBreakByEntityEvent
import org.bukkit.event.hanging.HangingBreakEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent

/** Ochrana mapy + celé bojové pravidlo (sníh, Grinch, smrt → body). */
class GameListener(private val plugin: SantaRush) : Listener {
    private val gm get() = plugin.gameManager
    private val cfg get() = plugin.configManager.config

    private fun bypass(p: Player) = p.gameMode == GameMode.CREATIVE && p.hasPermission("santarush.admin")

    // ---------- ochrana světa ----------

    @EventHandler
    fun onBreak(e: BlockBreakEvent) { if (!bypass(e.player)) e.isCancelled = true }

    @EventHandler
    fun onPlace(e: BlockPlaceEvent) { if (!bypass(e.player)) e.isCancelled = true }

    @EventHandler
    fun onDrop(e: PlayerDropItemEvent) { if (!bypass(e.player)) e.isCancelled = true }

    @EventHandler
    fun onSwap(e: PlayerSwapHandItemsEvent) { if (!bypass(e.player)) e.isCancelled = true }

    @EventHandler
    fun onInventoryClick(e: InventoryClickEvent) {
        val p = e.whoClicked as? Player ?: return
        if (!bypass(p)) e.isCancelled = true
    }

    @EventHandler
    fun onInventoryDrag(e: InventoryDragEvent) {
        val p = e.whoClicked as? Player ?: return
        if (!bypass(p)) e.isCancelled = true
    }

    @EventHandler
    fun onCombust(e: org.bukkit.event.entity.EntityCombustEvent) {
        if (gm.grinch.isGrinch(e.entity)) e.isCancelled = true // Grinch nehoří na slunci
    }

    @EventHandler
    fun onFood(e: FoodLevelChangeEvent) { e.isCancelled = true }

    @EventHandler
    fun onPickup(e: EntityPickupItemEvent) { if (e.entity is Player) e.isCancelled = true }

    // led, sníh a podobné bloky se v mapě nesmí roztápět
    @EventHandler
    fun onBlockFade(e: BlockFadeEvent) { e.isCancelled = true }

    // armor standy a rámečky v mapě se nesmí rozbít, otočit ani okrást (ani sněhovou koulí)
    @EventHandler
    fun onArmorStandManipulate(e: PlayerArmorStandManipulateEvent) { if (!bypass(e.player)) e.isCancelled = true }

    @EventHandler
    fun onHangingBreak(e: HangingBreakEvent) {
        val remover = (e as? HangingBreakByEntityEvent)?.remover
        if (remover is Player && bypass(remover)) return
        e.isCancelled = true
    }

    @EventHandler
    fun onInteractEntity(e: PlayerInteractEntityEvent) { if (!bypass(e.player)) e.isCancelled = true }

    @EventHandler
    fun onInteract(e: PlayerInteractEvent) {
        if (gm.tryToggleSpectatorByItem(e.player, e.item)) {
            e.isCancelled = true
            return
        }
        if (plugin.maps.handleVoteItem(e.player, e.item)) {
            e.isCancelled = true
            return
        }
        // blok nesmí reagovat, ale hod koulí musí fungovat
        if (e.hasBlock() && !bypass(e.player)) e.setUseInteractedBlock(Event.Result.DENY)
    }

    @EventHandler
    fun onSpawn(e: CreatureSpawnEvent) {
        // jediné povolené moby jsou ty, které spawnujeme pluginem (Grinch)
        if (e.spawnReason != CreatureSpawnEvent.SpawnReason.CUSTOM) e.isCancelled = true
    }

    @EventHandler
    fun onVanillaDeath(e: PlayerDeathEvent) {
        // pojistka – normálně sem nikdy nedojde
        e.deathMessage(null)
        e.keepInventory = true
        e.keepLevel = true
        e.drops.clear()
    }

    // ---------- chat ----------

    @EventHandler
    fun onChat(e: AsyncChatEvent) {
        val profile = gm.get(e.player)
        val spectatorChat = profile?.team == Teams.SPECTATOR && gm.status == Status.IN_GAME
        if (spectatorChat) {
            e.viewers().removeIf { v -> v is Player && gm.get(v)?.team != Teams.SPECTATOR }
        }
        val tag = if (spectatorChat) "<#D9D0D0>[Divák] " else ""
        e.renderer(ChatRenderer.viewerUnaware { source, _, message ->
            Msg.parse("$tag<#D9D0D0>${Msg.esc(source.name)} <#D9D0D0>» <white>").append(message)
        })
    }

    // ---------- boj ----------

    @EventHandler(priority = EventPriority.HIGH)
    fun onDamage(e: EntityDamageEvent) {
        val entity = e.entity
        when {
            entity is Player -> handlePlayerDamage(e, entity)
            entity is ArmorStand || entity is Hanging -> {
                val d = (e as? EntityDamageByEntityEvent)?.damager
                if (!(d is Player && bypass(d))) e.isCancelled = true
            }
            gm.grinch.isGrinch(entity) -> handleGrinchDamage(e)
        }
    }

    private fun handlePlayerDamage(e: EntityDamageEvent, victim: Player) {
        val profile = gm.get(victim)
        if (gm.status != Status.IN_GAME || profile == null || profile.team != Teams.PLAYER) {
            e.isCancelled = true
            if (e.cause == EntityDamageEvent.DamageCause.VOID && profile?.team == Teams.PLAYER) {
                gm.lobbyLocation()?.let { victim.teleport(it) }
            }
            return
        }
        if (e.cause == EntityDamageEvent.DamageCause.VOID) {
            e.isCancelled = true
            gm.respawn(victim)
            return
        }
        if (gm.isProtected(victim)) {
            e.isCancelled = true
            return
        }
        if (e !is EntityDamageByEntityEvent) {
            e.isCancelled = true
            return
        }

        var attacker: Player? = null
        var byGrinch = false
        var viaMega = false
        val damager = e.damager
        when {
            damager is Snowball && plugin.snowballs.isMarked(damager) -> {
                val shooter = damager.shooter as? Player
                if (shooter == null || shooter.uniqueId == victim.uniqueId || gm.get(shooter)?.team != Teams.PLAYER) {
                    e.isCancelled = true
                    return
                }
                attacker = shooter
                viaMega = plugin.snowballs.isRain(damager)
                e.damage = if (viaMega) cfg.mega.rainDamage else cfg.game.snowballDamage
            }
            gm.grinch.isGrinch(damager) -> {
                byGrinch = true
                e.damage = cfg.grinch.damage
            }
            else -> {
                e.isCancelled = true
                return
            }
        }

        if (victim.health - e.finalDamage <= 0.0) {
            e.isCancelled = true
            gm.handleDeath(victim, attacker, byGrinch, viaMega)
        }
    }

    private fun handleGrinchDamage(e: EntityDamageEvent) {
        if (gm.status != Status.IN_GAME) {
            e.isCancelled = true
            return
        }
        if (e.cause == EntityDamageEvent.DamageCause.VOID) return // nechá ho zemřít → respawn
        if (e !is EntityDamageByEntityEvent) {
            e.isCancelled = true
            return
        }

        val damager = e.damager
        val attacker: Player? = when {
            damager is Player -> damager
            damager is Snowball && plugin.snowballs.isMarked(damager) -> damager.shooter as? Player
            else -> null
        }
        if (attacker == null || gm.get(attacker)?.team != Teams.PLAYER) {
            e.isCancelled = true
            return
        }
        if (damager is Snowball) e.damage = if (plugin.snowballs.isRain(damager)) cfg.mega.rainDamage else cfg.game.snowballDamage
        gm.grinch.recordDamage(attacker)
    }

    @EventHandler
    fun onEntityDeath(e: EntityDeathEvent) {
        if (!gm.grinch.isGrinch(e.entity)) return
        e.drops.clear()
        e.droppedExp = 0
        gm.onGrinchKilled((e.entity as LivingEntity).location)
    }
}
