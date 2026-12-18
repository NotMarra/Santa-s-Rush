package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.models.Arena
import dev.notmarra.santaRush.models.InGameProfile
import dev.notmarra.santaRush.models.MapDefinition
import dev.notmarra.santaRush.models.PlayerProfile
import dev.notmarra.santaRush.utils.Msg
import dev.notmarra.santaRush.utils.say
import dev.notmarra.santaRush.utils.titleMsg
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.persistence.PersistentDataType
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.Vector
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class GameManager(private val plugin: SantaRush) {
    private val config get() = plugin.configManager.config

    var players: ConcurrentHashMap<UUID, InGameProfile> = ConcurrentHashMap()
        private set
    @Volatile
    var status: Status = Status.STARTING
    val maxPlayers: Int = Bukkit.getMaxPlayers()
    val spectators: Int
        get() = players.values.count { it.team == Teams.SPECTATOR }

    var timeToStart: Int = config.game.countdown
    val timeToStartFull: Int get() = config.game.fullCountdown
    var timeLeft: Int = 0
        private set
    var endingLeft: Int = 0
        private set

    /** Aktuální aréna (mapa + svět). Null v lobby, než skončí hlasování a mapa se načte. */
    var arena: Arena? = null
        private set
    var chosenMap: MapDefinition? = null
        private set
    var voteClosed = false
        private set
    private var prepGen = 0
    private var prepFailed = false
    private var forceStart = false

    private var gameSeconds = 0
    private var loopTask: BukkitTask? = null
    private var finishScheduled = false
    private val spectateItemKey = NamespacedKey(plugin, "spectate_toggle")

    val gifts = GiftManager(plugin)
    val grinch = GrinchManager(plugin)
    val effects = EffectManager(plugin)
    val board = ScoreboardManager(plugin)

    // ------------------------------------------------------------------
    // profily / hráči
    // ------------------------------------------------------------------

    fun add(player: Player) {
        val team = if (status == Status.WAITING || status == Status.STARTING) Teams.PLAYER else Teams.SPECTATOR
        players.putIfAbsent(player.uniqueId, InGameProfile(player.uniqueId, player.name, team))
        plugin.log.debug("${player.name} added to cache")
    }

    fun remove(player: Player) {
        players.remove(player.uniqueId)
        plugin.log.debug("${player.name} removed from cache")
    }

    fun get(player: Player): InGameProfile? = players[player.uniqueId]
    fun get(uuid: UUID): InGameProfile? = players[uuid]

    fun activePlayers(): List<Player> =
        players.values.filter { it.team == Teams.PLAYER }.mapNotNull { Bukkit.getPlayer(it.uuid) }

    fun ranking(): List<InGameProfile> =
        players.values.filter { it.team == Teams.PLAYER }
            .sortedWith(compareByDescending<InGameProfile> { it.score }.thenBy { it.name })

    fun changeTeam(player: Player) {
        if (players[player.uniqueId]?.team == Teams.SPECTATOR) changeTeam(player, Teams.PLAYER)
        else changeTeam(player, Teams.SPECTATOR)
    }

    fun changeTeam(player: Player, team: Teams) {
        val profile = players[player.uniqueId] ?: return
        profile.team = team
        player.gameMode = if (status == Status.WAITING) GameMode.ADVENTURE
        else if (team == Teams.SPECTATOR) GameMode.SPECTATOR else GameMode.ADVENTURE
        if (status == Status.WAITING) {
            giveLobbyToggleItem(player)
            player.say(if (team == Teams.SPECTATOR) "<#A08A8A>Jsi nyní <#A08A8A>Divák<#A08A8A>." else "<#A08A8A>Jsi nyní <green>Hráč<#A08A8A>.")
        }
    }

    fun handleJoin(player: Player) {
        add(player)
        val profile = players[player.uniqueId] ?: return
        resetPlayer(player)

        if (profile.team == Teams.SPECTATOR) {
            player.gameMode = if (status == Status.WAITING) GameMode.ADVENTURE else GameMode.SPECTATOR
            val target = if (status == Status.IN_GAME) pickSpawn() else lobbyLocation()
            target?.let { player.teleport(it) }
        } else {
            player.gameMode = GameMode.ADVENTURE
            lobbyLocation()?.let { player.teleport(it) }
        }
        if (status == Status.WAITING) {
            giveLobbyToggleItem(player)
            if (plugin.maps.votingEnabled() && !voteClosed) {
                player.say("<#A08A8A>Hlasuj o mapu: <yellow>/santa vote<#A08A8A> nebo klikni na <aqua>mapu<#A08A8A> v hotbaru.")
            }
        }

        board.create(player)
        val count = Bukkit.getOnlinePlayers().size
        Bukkit.broadcast(Msg.prefixed("<green>+ <white>${Msg.esc(player.name)} <#A08A8A>($count/$maxPlayers)"))
        checkFullServer()
    }

    fun handleQuit(player: Player) {
        val profile = players[player.uniqueId]
        if (profile != null && status == Status.IN_GAME && profile.team == Teams.PLAYER) {
            if (profile.carrying > 0) {
                gifts.dropGifts(player.location, profile.carrying)
                profile.carrying = 0
            }
            // odpojení = prohra, ale doručené dárky a zabití se počítají
            profile.statsSaved = true
            plugin.database.addStatsAsync(
                listOf(PlayerProfile(profile.uuid, profile.name, 0, 1, 1, profile.present_delivered, profile.grinch_killed))
            )
        }
        board.remove(player)
        players.remove(player.uniqueId)
        Bukkit.broadcast(Msg.prefixed("<#e1254d>- <white>${Msg.esc(player.name)}"))

        if (status == Status.IN_GAME) {
            val threshold = if (config.game.minPlayers >= 2) 2 else 1
            if (activePlayers().size < threshold) {
                Msg.broadcast("<yellow>Nedostatek hráčů, hra končí.")
                endGame()
            }
        }
    }

    fun resetPlayer(player: Player) {
        player.inventory.clear()
        player.health = 20.0
        player.foodLevel = 20
        player.saturation = 20f
        player.exp = 0f
        player.level = 0
        player.fireTicks = 0
        player.fallDistance = 0f
        player.activePotionEffects.forEach { player.removePotionEffect(it.type) }
        player.isInvulnerable = false
        player.allowFlight = false
        player.isFlying = false
    }

    fun isProtected(player: Player): Boolean =
        (players[player.uniqueId]?.invulnerableUntil ?: 0L) > System.currentTimeMillis()

    // ------------------------------------------------------------------
    // lokace
    // ------------------------------------------------------------------

    fun lobbyLocation(): Location? = Bukkit.getWorld(config.world)?.let { config.lobby.toLocation(it) }

    fun arenaWorld(): World? = arena?.world

    fun spawnLocations(): List<Location> = arena?.let { a -> a.map.spawnPoints.map { it.toLocation(a.world) } } ?: emptyList()

    fun giftSpawnLocations(): List<Location> = arena?.let { a ->
        a.map.giftsSpawn.ifEmpty { a.map.spawnPoints }.map { it.toLocation(a.world) }
    } ?: emptyList()

    fun deliveryLocations(): List<Location> = arena?.let { a -> a.map.deliveryPoints.map { it.toLocation(a.world) } } ?: emptyList()

    fun grinchSpawnLocations(): List<Location> = arena?.let { a ->
        a.map.grinchSpawnPoints.ifEmpty { a.map.spawnPoints }.map { it.toLocation(a.world) }
    } ?: emptyList()

    /** Vybere spawn; pokud je zadáno [avoid], tak ten nejvzdálenější od těchto bodů. */
    fun pickSpawn(avoid: Collection<Location> = emptyList()): Location? {
        val world = arenaWorld() ?: return lobbyLocation()
        val spawns = spawnLocations()
        if (spawns.isEmpty()) return lobbyLocation()
        val others = avoid.filter { it.world == world }
        if (others.isEmpty()) return spawns.random()
        return spawns.maxByOrNull { s -> others.minOf { it.distanceSquared(s) } } ?: spawns.random()
    }

    // ------------------------------------------------------------------
    // životní cyklus
    // ------------------------------------------------------------------

    fun run() {
        status = Status.WAITING
        timeToStart = config.game.countdown
        finishScheduled = false
        Bukkit.getOnlinePlayers().forEach { handleJoin(it) }

        loopTask?.cancel()
        loopTask = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick() }, 20L, 20L)
        board.start()
        effects.start()
        plugin.log.info("Hra je připravená, čekám na hráče.")
    }

    private fun tick() {
        when (status) {
            Status.WAITING -> tickWaiting()
            Status.IN_GAME -> tickInGame()
            Status.ENDING -> tickEnding()
            else -> {}
        }
    }

    private fun tickWaiting() {
        if (!forceStart && activePlayers().size < config.game.minPlayers) {
            timeToStart = config.game.countdown
            if (voteClosed) reopenVoting() // hráči odešli – znovu otevřeme hlasování a uvolníme mapu
            return
        }
        checkFullServer()
        if (timeToStart > 0) timeToStart--

        val t = timeToStart
        if (!voteClosed && t <= config.voting.closeSeconds) closeVoting()
        if (t in setOf(60, 30, 20, 15, 10) || t in 1..5) {
            Msg.broadcast("<yellow>Hra začíná za <gold>$t</gold> ${Msg.seconds(t)}!")
            for (p in Bukkit.getOnlinePlayers()) {
                p.playSound(p.location, Sound.BLOCK_NOTE_BLOCK_HAT, 1f, if (t <= 5) 1.6f else 1f)
                if (t <= 5) p.titleMsg("<gold><bold>$t", "<#A08A8A>Připrav se!", 0, 900, 100)
            }
        }
        if (t <= 0) {
            when {
                arena != null -> startGame()
                prepFailed -> {
                    Msg.broadcast("<#e1254d>Mapu se nepodařilo načíst, losuji jinou.")
                    timeToStart = maxOf(config.voting.closeSeconds, 5) + 1
                    reopenVoting()
                }
                else -> Bukkit.getOnlinePlayers().forEach { it.sendActionBar(Msg.parse("<yellow>Načítám mapu...")) }
            }
        }
    }

    // ------------------------------------------------------------------
    // hlasování o mapě / příprava arény
    // ------------------------------------------------------------------

    private fun closeVoting() {
        voteClosed = true
        val maps = plugin.maps
        val counts = maps.voteCounts()
        val winner = maps.resolveWinner()
        chosenMap = winner

        maps.closeGuis()
        for (p in Bukkit.getOnlinePlayers()) {
            if (maps.isVoteItem(p.inventory.getItem(MapManager.VOTE_SLOT))) p.inventory.setItem(MapManager.VOTE_SLOT, null)
        }
        if (maps.votingEnabled()) {
            val n = counts[winner.id] ?: 0
            Msg.broadcast("<green>Hlasování skončilo! <#A08A8A>Hraje se mapa <yellow>${Msg.esc(winner.displayName)}<#A08A8A> ($n ${Msg.plural(n, "hlas", "hlasy", "hlasů")}).")
        }

        val gen = ++prepGen
        prepFailed = false
        maps.prepare(winner) { a ->
            if (gen != prepGen || status != Status.WAITING) { // mezitím se hlasování znovu otevřelo
                a?.let { maps.release(it) }
                return@prepare
            }
            if (a == null) {
                maps.markFailed(winner.id)
                prepFailed = true
            } else arena = a
        }
    }

    private fun reopenVoting() {
        prepGen++
        arena?.let { plugin.maps.release(it) }
        arena = null
        chosenMap = null
        voteClosed = false
        prepFailed = false
        Bukkit.getOnlinePlayers().forEach { giveLobbyToggleItem(it) }
    }

    private fun releaseArena() {
        prepGen++
        arena?.let { plugin.maps.release(it) }
        arena = null
        chosenMap = null
        voteClosed = false
        prepFailed = false
        forceStart = false
        plugin.maps.clearVotes()
    }

    /** Admin /santa forcestart – hra se spustí, jakmile je načtená mapa (bez ohledu na počet hráčů). */
    fun requestForceStart(): Boolean {
        if (status != Status.WAITING) return false
        forceStart = true
        timeToStart = 0
        return true
    }

    private fun checkFullServer() {
        if (Bukkit.getOnlinePlayers().size >= maxPlayers && timeToStart > timeToStartFull) {
            timeToStart = timeToStartFull
        }
    }

    private fun tickInGame() {
        gameSeconds++
        timeLeft--

        if (gameSeconds % config.game.snowballRefillSeconds.coerceAtLeast(1) == 0) {
            activePlayers().forEach { plugin.snowballs.refill(it) }
        }

        val t = timeLeft
        if (t in setOf(120, 60, 30, 10) || t in 1..5) {
            Msg.broadcast("<yellow>Do konce hry zbývá <gold>${Msg.clock(t)}</gold>!")
            if (t <= 5) Bukkit.getOnlinePlayers().forEach { it.playSound(it.location, Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 1f) }
        }
        if (timeLeft <= 0) endGame()
    }

    private fun tickEnding() {
        // po 0 už neodečítáme – jinak by při čekání na teleport do lobby šel čas do mínusu
        if (endingLeft > 0) endingLeft--
        if (endingLeft <= 0 && !finishScheduled) {
            finishScheduled = true
            finish()
        }
    }

    fun startGame() {
        if (status != Status.WAITING) return
        if (arena == null) {
            plugin.log.warn("startGame bez připravené mapy – čekám.")
            return
        }
        status = Status.IN_GAME
        forceStart = false
        timeLeft = config.game.gameDuration
        gameSeconds = 0
        finishScheduled = false

        val spawns = spawnLocations().shuffled()
        val protectUntil = System.currentTimeMillis() + config.game.respawnProtectionSeconds * 1000L

        var i = 0
        for (profile in players.values) {
            val p = Bukkit.getPlayer(profile.uuid) ?: continue
            profile.resetRound()
            resetPlayer(p)
            val spawn = if (spawns.isNotEmpty()) spawns[i++ % spawns.size] else pickSpawn()
            spawn?.let { p.teleport(it) }

            if (profile.team == Teams.PLAYER) {
                p.gameMode = GameMode.ADVENTURE
                profile.invulnerableUntil = protectUntil
                plugin.snowballs.giveSnowball(p, config.game.snowballStart)
                p.titleMsg(
                    "<gradient:#ee4c3c:#e1254d:#2ecc71><bold>SANTA RUSH</bold></gradient>",
                    "<#A08A8A>Sbírej dárky a doruč je na označená místa!", 300, 2500, 500
                )
                p.playSound(p.location, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.4f, 1.6f)
            } else {
                p.gameMode = GameMode.SPECTATOR
            }
        }

        gifts.start()
        grinch.start()
        Msg.broadcast("<green>Hra začala! <#A08A8A>Max <yellow>${config.game.maxCarry}</yellow> dárky najednou. Pozor na Grinche!")
        sendIntro()
    }

    /** Text po startu hry: o čem hra je, kdo ji vytvořil a kdo postavil mapy. */
    private fun sendIntro() {
        val info = config.info
        val creators = info.creators.joinToString("<#A08A8A>, ") { "<white>${Msg.esc(it)}" }
        val map = arena?.map
        val builderNames = map?.builders.orEmpty().ifEmpty { info.mapBuilders }
        val builders = builderNames.joinToString("<#A08A8A>, ") { "<white>${Msg.esc(it)}" }

        val lines = mutableListOf<String>()
        lines += " "
        lines += "<gradient:#ee4c3c:#e1254d:#2ecc71><bold>═══════ SANTA RUSH ═══════</bold></gradient>"
        lines += "<#A08A8A>Santa nestíhá rozvoz dárků a potřebuje tvoji pomoc!"
        lines += "<yellow>▪ <#A08A8A>Sbírej dárky na mapě (max <yellow>${config.game.maxCarry}</yellow> najednou) a odnášej je na <green>doručovací body<#A08A8A> (ty se náhodně přesouvají)."
        lines += "<yellow>▪ <#A08A8A>Ostatní hráče sundáváš <aqua>sněhovými koulemi<#A08A8A> – kdo je sundán, upustí dárky."
        lines += "<yellow>▪ <#A08A8A>Po mapě loví <green>Grinch<#A08A8A>. Když ho porazíš, dostaneš <gold>+${config.points.killGrinch}</gold> ${Msg.points(config.points.killGrinch)}."
        if (config.mega.enabled && (config.mega.onPlayerKill || config.mega.onGrinchKill)) {
            lines += "<yellow>▪ <#A08A8A>Za sundání hráče nebo Grinche získáš <aqua>MEGA SNĚHOVOU KOULI<#A08A8A> – spustí sněhovou bouři kolem ostatních."
        }
        lines += "<yellow>▪ <#A08A8A>Vyhrává ten, kdo má na konci nejvíc bodů."
        lines += " "
        if (info.creators.isNotEmpty()) lines += "<#A08A8A>Minihru vytvořil: $creators"
        if (map != null && plugin.maps.maps.isNotEmpty()) lines += "<#A08A8A>Mapa: <yellow>${Msg.esc(map.displayName)}"
        if (builderNames.isNotEmpty()) lines += "<#A08A8A>Autoři mapy: $builders"
        lines += "<gradient:#ee4c3c:#e1254d:#2ecc71><bold>═════════════════════════</bold></gradient>"
        lines += " "

        for (line in lines) Bukkit.broadcast(Msg.parse(line))
    }

    // ------------------------------------------------------------------
    // herní logika
    // ------------------------------------------------------------------

    fun onGiftPickedUp(player: Player) {
        val profile = get(player) ?: return
        profile.carrying++
        syncCarry(player, profile)
        player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 1f, 1.3f)
        player.playSound(player.location, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f)
        effects.pickupEffect(player.location)
        player.sendActionBar(
            Msg.parse("<gold>Dárek sebrán <#A08A8A>(<yellow>${profile.carrying}/${config.game.maxCarry}<#A08A8A>) <#A08A8A>- <green>odnes ho na doručovací bod")
        )
    }

    fun deliver(player: Player, profile: InGameProfile, at: Location) {
        val n = profile.carrying
        if (n <= 0) return
        val pts = n * config.points.delivery
        profile.carrying = 0
        val gained = addScore(profile, pts)
        profile.present_delivered += n
        syncCarry(player, profile)
        effects.deliveryEffect(at, player)
        player.sendActionBar(
            Msg.parse("<green><bold>+$gained</bold> ${Msg.points(gained)} <#A08A8A>(doručeno $n ${Msg.gifts(n)})")
        )
    }

    /** Smrt hráče – nikdy nenecháme proběhnout vanilla smrt, jen "respawn" na místě. */
    fun handleDeath(victim: Player, killer: Player?, byGrinch: Boolean, viaMega: Boolean = false) {
        if (status != Status.IN_GAME) return
        val profile = get(victim) ?: return

        val delta = if (byGrinch) config.points.grinchKillsPlayer else config.points.death
        val appliedDelta = addScore(profile, delta)
        profile.deaths++

        if (profile.carrying > 0) {
            gifts.dropGifts(victim.location, profile.carrying)
            profile.carrying = 0
            syncCarry(victim, profile)
        }
        effects.deathEffect(victim.location)

        val who = Msg.esc(victim.name)
        if (killer != null) {
            val kp = get(killer)
            if (kp != null) {
                kp.player_kills++
                addScore(kp, config.points.playerKill)
                killer.playSound(killer.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.8f)
                killer.sendActionBar(Msg.parse("<aqua>Trefil jsi hráče <white>$who"))
                // MEGA koule za sundání hráče (ne za kill z deště, ať se to nezacyklí)
                if (!viaMega && config.mega.onPlayerKill) plugin.mega.give(killer, "sundání hráče")
            }
            Bukkit.broadcast(Msg.prefixed("<aqua>${Msg.esc(killer.name)} <#A08A8A>sundal sněhem <white>$who <#e1254d>($appliedDelta)"))
        } else {
            Bukkit.broadcast(Msg.prefixed("<green>Grinch <#A08A8A>dostal <white>$who <#e1254d>($appliedDelta)"))
        }

        victim.titleMsg(
            "<#e1254d><bold>Zemřel jsi",
            "<#A08A8A>${if (appliedDelta < 0) "<#e1254d>$appliedDelta" else "<green>+$appliedDelta"} <#A08A8A>${Msg.points(appliedDelta)}",
            100, 1200, 300
        )
        respawn(victim)
    }

    /** Teleport na spawn, plný život, krátká ochrana (svítí). */
    fun respawn(player: Player) {
        val profile = get(player) ?: return
        player.health = 20.0
        player.fireTicks = 0
        player.fallDistance = 0f
        player.velocity = Vector(0.0, 0.0, 0.0)
        player.activePotionEffects.forEach { player.removePotionEffect(it.type) }

        // pokud spadl do voidu s dárky, vrátíme je na mapu
        if (profile.carrying > 0 && player.location.y < (player.world.minHeight + 5)) {
            gifts.dropGifts(player.location, profile.carrying)
            profile.carrying = 0
            syncCarry(player, profile)
        }

        pickSpawn(listOfNotNull(grinch.location()))?.let { player.teleport(it) }

        val seconds = config.game.respawnProtectionSeconds
        profile.invulnerableUntil = System.currentTimeMillis() + seconds * 1000L
        player.addPotionEffect(PotionEffect(PotionEffectType.GLOWING, seconds * 20, 0, false, false))
    }

    fun onGrinchKilled(location: Location) {
        val killer = grinch.takeLastDamager()
        effects.grinchDeathEffect(location)

        if (killer != null) {
            val profile = get(killer)
            if (profile != null) {
                addScore(profile, config.points.killGrinch)
                profile.grinch_killed++
                killer.titleMsg("<green><bold>GRINCH PORAŽEN!", "<gold>+${config.points.killGrinch} ${Msg.points(config.points.killGrinch)}", 100, 1800, 400)
                killer.playSound(killer.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f)
                if (config.mega.onGrinchKill) plugin.mega.give(killer, "porážku Grinche")
            }
            Bukkit.broadcast(Msg.prefixed("<gold>${Msg.esc(killer.name)} <#A08A8A>porazil <green>Grinche<#A08A8A>! <yellow>+${config.points.killGrinch}"))
        } else {
            Msg.broadcast("<green>Grinch</green> <#A08A8A>zmizel z mapy.")
        }
        grinch.scheduleRespawn()
    }

    /** Dárek v hotbaru (slot 9) + hlava na hlavě = vizuální indikace, kolik toho nosíš. */
    fun syncCarry(player: Player, profile: InGameProfile) {
        val inv = player.inventory
        if (profile.carrying <= 0) {
            inv.setItem(8, null)
            inv.setHelmet(null)
        } else {
            val item = gifts.headItem.clone()
            item.amount = profile.carrying
            item.editMeta { meta ->
                meta.displayName(Msg.parse("<!italic><gold><bold>Dárek"))
                meta.lore(listOf(Msg.parse("<!italic><#A08A8A>Odnes ho na doručovací bod")))
            }
            inv.setItem(8, item)
            inv.setHelmet(gifts.headItem.clone())
        }
    }

    // ------------------------------------------------------------------
    // konec hry
    // ------------------------------------------------------------------

    fun endGame() {
        if (status != Status.IN_GAME) return
        status = Status.ENDING
        endingLeft = config.game.endingSeconds
        finishScheduled = false
        gifts.stop()
        grinch.stop()
        plugin.mega.stop()
        effects.clearMarkers()

        val ranking = ranking()
        val top = ranking.firstOrNull()?.score ?: 0
        val winners = if (top > 0) ranking.filter { it.score == top } else emptyList()

        // uložení statistik (jen přírůstky, async)
        val deltas = ranking.filter { !it.statsSaved }.map { p ->
            val won = p in winners
            p.statsSaved = true
            PlayerProfile(p.uuid, p.name, if (won) 1 else 0, if (won) 0 else 1, 1, p.present_delivered, p.grinch_killed)
        }
        plugin.database.addStatsAsync(deltas)

        // výsledky
        val medals = listOf("<gold>1.", "<#A08A8A>2.", "<#cd7f32>3.")
        Bukkit.broadcast(Msg.parse(" "))
        Bukkit.broadcast(Msg.parse("<gradient:#ee4c3c:#e1254d:#2ecc71><bold>═══════ KONEC HRY ═══════</bold></gradient>"))
        ranking.take(3).forEachIndexed { i, p ->
            Bukkit.broadcast(Msg.parse(" ${medals[i]} <white>${Msg.esc(p.name)} <#A08A8A>- <yellow>${p.score} ${Msg.points(p.score)}"))
        }
        Bukkit.broadcast(Msg.parse(" "))

        val winnerNames = winners.joinToString(", ") { Msg.esc(it.name) }
        for (p in Bukkit.getOnlinePlayers()) {
            val profile = players[p.uniqueId]
            if (profile?.team == Teams.PLAYER) {
                resetPlayer(p)
                p.gameMode = GameMode.ADVENTURE
                val rank = ranking.indexOf(profile) + 1
                p.say("<#A08A8A>Skončil jsi na <yellow>$rank. místě <#A08A8A>se skóre <gold>${profile.score}<#A08A8A>. Doručeno: <green>${profile.present_delivered}<#A08A8A>, Grinch: <green>${profile.grinch_killed}")
            }
            p.titleMsg(
                "<gold><bold>KONEC HRY",
                if (winners.isEmpty()) "<#A08A8A>Remíza bez vítěze" else "<yellow>Vítěz: <white>$winnerNames",
                300, 4000, 800
            )
            p.playSound(p.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f)
        }
        effects.celebrate(winners.mapNotNull { Bukkit.getPlayer(it.uuid) }, config.game.endingSeconds)
    }

    private fun finish() {
        val lobby = config.network.lobbyServer
        if (lobby.isNotBlank()) {
            Bukkit.getOnlinePlayers().forEach { connect(it, lobby) }
        }
        plugin.server.scheduler.runTaskLater(plugin, Runnable {
            if (config.network.shutdownAfterGame) Bukkit.shutdown() else resetGame()
        }, 40L)
    }

    private fun connect(player: Player, server: String) {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            it.writeUTF("Connect")
            it.writeUTF(server)
        }
        player.sendPluginMessage(plugin, "BungeeCord", out.toByteArray())
    }

    /** Nová hra na stejné instanci (když není zapnuté shutdownAfterGame). */
    fun resetGame() {
        gifts.stop()
        grinch.stop()
        plugin.mega.stop()
        effects.clearMarkers()
        players.keys.removeIf { Bukkit.getPlayer(it) == null }
        status = Status.WAITING
        timeToStart = config.game.countdown
        timeLeft = 0
        finishScheduled = false
        for (profile in players.values) {
            profile.resetRound()
            profile.team = Teams.PLAYER
            val p = Bukkit.getPlayer(profile.uuid) ?: continue
            resetPlayer(p)
            p.gameMode = GameMode.ADVENTURE
            giveLobbyToggleItem(p)
            lobbyLocation()?.let { p.teleport(it) }
            p.titleMsg("<green><bold>Další hra se chystá", "<#A08A8A>Čekáme na hráče v lobby", 200, 2000, 400)
        }
        releaseArena() // hráči už jsou v lobby – dočasný svět se uvolní a smaže
        Bukkit.getOnlinePlayers().forEach { giveLobbyToggleItem(it) }
        Msg.broadcast("<green>Vítejte zpět v lobby! <#A08A8A>Další hra začne, jakmile bude dost hráčů (<yellow>${config.game.minPlayers}</yellow>).")
    }

    fun tryToggleSpectatorByItem(player: Player, item: ItemStack?): Boolean {
        if (status != Status.WAITING) return false
        val profile = get(player) ?: return false
        val stack = item ?: return false
        if (stack.type != Material.COMPASS) return false
        val marked = stack.itemMeta?.persistentDataContainer?.has(spectateItemKey, PersistentDataType.BYTE) == true
        if (!marked) return false
        val toTeam = if (profile.team == Teams.SPECTATOR) Teams.PLAYER else Teams.SPECTATOR
        changeTeam(player, toTeam)
        player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1f, 1.1f)
        return true
    }

    private fun giveLobbyToggleItem(player: Player) {
        if (status != Status.WAITING) return
        val profile = get(player) ?: return
        val item = ItemStack(Material.COMPASS)
        item.editMeta { meta ->
            val toSpectator = profile.team != Teams.SPECTATOR
            meta.displayName(
                Msg.parse(
                    if (toSpectator) "<!italic><yellow><bold>Režim Divák" else "<!italic><green><bold>Režim Hráč"
                )
            )
            meta.lore(
                listOf(
                    Msg.parse(
                        if (toSpectator) "<!italic><#A08A8A>Klikni pro přepnutí na <#A08A8A>Diváka"
                        else "<!italic><#A08A8A>Klikni pro přepnutí na <green>Hráče"
                    )
                )
            )
            meta.persistentDataContainer.set(spectateItemKey, PersistentDataType.BYTE, 1)
        }
        player.inventory.setItem(4, item)
        if (plugin.maps.votingEnabled() && !voteClosed) player.inventory.setItem(MapManager.VOTE_SLOT, plugin.maps.createVoteItem())
    }

    private fun addScore(profile: InGameProfile, delta: Int): Int {
        val before = profile.score
        profile.score = (before + delta).coerceAtLeast(0)
        return profile.score - before
    }

    /** Admin příkaz /santa forcestop */
    fun forceStop() {
        when (status) {
            Status.IN_GAME -> endGame()
            else -> {}
        }
    }

    fun shutdown() {
        loopTask?.cancel()
        loopTask = null
        gifts.stop()
        grinch.stop()
        plugin.mega.stop()
        effects.stop()
        board.stop()
        arena?.let { plugin.maps.release(it, sync = true) }
        arena = null

        if (status == Status.IN_GAME) {
            // server se vypíná uprostřed hry: uložíme aspoň doručené dárky / zabití (bez výhry/prohry)
            val deltas = players.values.filter { it.team == Teams.PLAYER && !it.statsSaved }
                .map { PlayerProfile(it.uuid, it.name, 0, 0, 0, it.present_delivered, it.grinch_killed) }
            plugin.database.addStatsBlocking(deltas)
        }
    }
}
