package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.utils.Msg
import io.papermc.paper.scoreboard.numbers.NumberFormat
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.scheduler.BukkitTask
import org.bukkit.scoreboard.Criteria
import org.bukkit.scoreboard.DisplaySlot
import org.bukkit.scoreboard.Objective
import org.bukkit.scoreboard.Scoreboard
import org.bukkit.scoreboard.Team
import java.util.UUID

/**
 * Sidebar bez blikání (každý řádek = team s prefixem, skóre číslo je schované)
 * + tablist (header/footer, jméno se skóre, řazení podle bodů).
 * Každý hráč má vlastní Scoreboard, a tak může mít vlastní řádky.
 */
class ScoreboardManager(private val plugin: SantaRush) {
    private companion object {
        const val MAX_LINES = 15
        const val TITLE_FRAMES = 60
    }

    private class Board(val scoreboard: Scoreboard, val objective: Objective, val teams: List<Team>) {
        val lastLine = arrayOfNulls<Component>(MAX_LINES)
        val lastScore = IntArray(MAX_LINES) { Int.MIN_VALUE }
        var lastTitle: Component? = null
    }

    private val entries = (0 until MAX_LINES).map { "\u00a7${Integer.toHexString(it)}\u00a7r" }
    private val boards = HashMap<UUID, Board>()
    private val lastTab = HashMap<UUID, Component>()
    private var task: BukkitTask? = null
    private var titleTask: BukkitTask? = null
    private var frame = 0
    private var titleFrame = 0

    private val gm get() = plugin.gameManager
    private val config get() = plugin.configManager.config

    fun start() {
        stop()
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { refresh() }, 10L, 5L)
        // titulek má vlastní, rychlejší task => plynulá animace gradientu
        titleTask = plugin.server.scheduler.runTaskTimer(plugin, Runnable { animateTitle() }, 10L, 2L)
    }

    fun stop() {
        task?.cancel()
        task = null
        titleTask?.cancel()
        titleTask = null
    }

    /** Plynulý gradient: 60 snímků po 2 tickách = 6 s na celý cyklus (phase -1 → 1 se plynule zacyklí). */
    private fun animateTitle() {
        titleFrame = (titleFrame + 1) % TITLE_FRAMES
        val phase = titleFrame * (2.0 / TITLE_FRAMES) - 1.0
        val title = Msg.parse("<gradient:#ee4c3c:#e1254d:#2ecc71:$phase><bold>❄ SANTA RUSH ❄</bold></gradient>")
        for (board in boards.values) {
            board.objective.displayName(title)
            board.lastTitle = title
        }
    }

    fun create(player: Player) {
        val sb = Bukkit.getScoreboardManager().newScoreboard
        val obj = sb.registerNewObjective("santarush", Criteria.DUMMY, Component.text("SantaRush"))
        obj.displaySlot = DisplaySlot.SIDEBAR
        obj.numberFormat(NumberFormat.blank()) // schová červená čísla vpravo (Paper API)

        val teams = entries.mapIndexed { i, entry ->
            val t = sb.registerNewTeam("line$i")
            t.addEntry(entry)
            t
        }
        boards[player.uniqueId] = Board(sb, obj, teams)
        player.scoreboard = sb
        update(player)
    }

    fun remove(player: Player) {
        boards.remove(player.uniqueId)
        lastTab.remove(player.uniqueId)
    }

    fun refresh() {
        frame++
        for (p in Bukkit.getOnlinePlayers()) update(p)
        if (frame % 2 == 0) updateTablist()
    }

    // ---------------- sidebar ----------------

    private fun update(player: Player) {
        val board = boards[player.uniqueId] ?: return

        val lines = buildLines(player).take(MAX_LINES)
        for (i in 0 until MAX_LINES) {
            if (i < lines.size) {
                val c = lines[i]
                if (board.lastLine[i] != c) {
                    board.teams[i].prefix(c)
                    board.lastLine[i] = c
                }
                val score = lines.size - i
                if (board.lastScore[i] != score) {
                    board.objective.getScore(entries[i]).score = score
                    board.lastScore[i] = score
                }
            } else if (board.lastLine[i] != null) {
                board.scoreboard.resetScores(entries[i])
                board.lastLine[i] = null
                board.lastScore[i] = Int.MIN_VALUE
            }
        }
    }

    private fun buildLines(player: Player): List<Component> {
        val profile = gm.get(player)
        val lines = ArrayList<Component>()
        fun add(text: String = "") {
            lines.add(if (text.isEmpty()) Component.empty() else Msg.parse(text))
        }
        val footer = "<#D9D0D0>enchant.cz</#D9D0D0>"

        when (gm.status) {
            Status.WAITING -> {
                val min = config.game.minPlayers
                val active = gm.activePlayers().size
                add()
                add("<#D9D0D0>Hráči: <white>${Bukkit.getOnlinePlayers().size}<#D9D0D0>/<white>${gm.maxPlayers}")
                if (active < min) add("<yellow>Čekáme na hráče <#D9D0D0>($active/$min)")
                else add("<#D9D0D0>Start za: <green>${gm.timeToStart}s")
                if (plugin.maps.maps.isNotEmpty()) {
                    val chosen = gm.chosenMap
                    add(if (chosen != null) "<#D9D0D0>Mapa: <white>${Msg.esc(chosen.displayName)}" else "<#D9D0D0>Mapa: <yellow>hlasování")
                }
                add()
                add("<#D9D0D0>Role: " + (if (profile?.team == Teams.SPECTATOR) "<#D9D0D0>Divák" else "<green>Hráč"))
                add()
                add(footer)
            }

            Status.IN_GAME -> {
                val ranking = gm.ranking()
                add()
                add("<#D9D0D0>Zbývá: <white>${Msg.clock(gm.timeLeft)}")
                add()
                if (profile != null && profile.team == Teams.PLAYER) {
                    add("<#D9D0D0>Skóre: <gold><bold>${profile.score}")
                    add("<#D9D0D0>Doručeno: <green>${profile.present_delivered}")
                    add("<#D9D0D0>Nosíš: <yellow>${profile.carrying}<#D9D0D0>/<yellow>${config.game.maxCarry}")
                } else {
                    add("<#D9D0D0>Sleduješ hru")
                }
                add()
                add("<gold><bold>Žebříček")
                ranking.take(3).forEachIndexed { i, p ->
                    val own = p.uuid == player.uniqueId
                    add("<yellow>${i + 1}. ${if (own) "<aqua>" else "<white>"}${Msg.esc(p.name)} <#D9D0D0>- <gold>${p.score}")
                }
                add()
                add("<#D9D0D0>Grinch: ${gm.grinch.statusLine()}")
                add()
                add(footer)
            }

            Status.ENDING -> {
                val ranking = gm.ranking()
                add()
                add("<gold><bold>Konec hry!")
                add()
                ranking.take(3).forEachIndexed { i, p ->
                    add("<yellow>${i + 1}. <white>${Msg.esc(p.name)} <#D9D0D0>- <gold>${p.score}")
                }
                add()
                if (gm.endingLeft > 0) add("<#D9D0D0>Další hra za: <white>${gm.endingLeft}s")
                else add("<yellow>Teleportace do lobby...")
                add()
                add(footer)
            }

            else -> {
                add()
                add("<#D9D0D0>Načítání...")
            }
        }
        return lines
    }

    // ---------------- tablist ----------------

    private fun updateTablist() {
        val online = Bukkit.getOnlinePlayers()
        val ranking = gm.ranking()
        val inRound = gm.status == Status.IN_GAME || gm.status == Status.ENDING

        val header = Msg.parse(
            "\n<gradient:#ee4c3c:#e1254d:#2ecc71><bold>❄ SANTA RUSH ❄</bold></gradient>\n" +
                "<#D9D0D0>Sbírej dárky, doručuj je a přežij Grinche!\n"
        )

        for (p in online) {
            val profile = gm.get(p)
            val phase = when (gm.status) {
                Status.WAITING -> "<yellow>Lobby"
                Status.IN_GAME -> "<green>Hra běží <#D9D0D0>(${Msg.clock(gm.timeLeft)})"
                Status.ENDING -> "<gold>Konec hry"
                else -> "<#D9D0D0>Načítání"
            }
            val footer = Msg.parse(
                "\n<#D9D0D0>Hráči: <white>${online.size}<#D9D0D0>/<white>${gm.maxPlayers} <#D9D0D0>| <#D9D0D0>Ping: <green>${p.ping}ms\n$phase\n"
            )
            p.sendPlayerListHeaderAndFooter(header, footer)

            val name = Msg.esc(p.name)
            val component = when {
                profile == null -> Msg.parse("<white>$name")
                profile.team == Teams.SPECTATOR -> Msg.parse("<#D9D0D0>[Divák] <#D9D0D0>$name")
                inRound -> {
                    val rank = ranking.indexOf(profile) + 1
                    val star = if (rank == 1 && profile.score > 0) "<gold>★ " else ""
                    Msg.parse("$star<white>$name <#D9D0D0>[<gold>${profile.score}<#D9D0D0>]")
                }
                else -> Msg.parse("<white>$name")
            }
            if (lastTab[p.uniqueId] != component) {
                p.playerListName(component)
                lastTab[p.uniqueId] = component
            }
            // vyšší hodnota = výš v tabu (pokud je u tebe pořadí obráceně, dej tu mínus)
            p.playerListOrder = if (profile != null && inRound && profile.team == Teams.PLAYER) profile.score else 0
        }
    }
}
