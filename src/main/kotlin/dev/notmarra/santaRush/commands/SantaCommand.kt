package dev.notmarra.santaRush.commands

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.models.PlayerProfile
import dev.notmarra.santaRush.utils.Msg
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class SantaCommand(private val plugin: SantaRush) : Command(
    "santarush",
    "SantaRush hlavní příkaz",
    "/santarush <stats|top|spectate|forcestart|forcestop|reload>",
    listOf("santa")
) {
    private fun isAdmin(s: CommandSender) = s.hasPermission("santarush.admin")

    override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean {
        when (args.firstOrNull()?.lowercase()) {
            "stats" -> stats(sender, args.getOrNull(1))
            "top" -> top(sender, args.getOrNull(1) ?: "wins")
            "spectate" -> spectate(sender)
            "forcestart" -> admin(sender) {
                if (plugin.gameManager.status != Status.WAITING) reply(sender, "<red>Hru lze spustit jen v lobby.")
                else { plugin.gameManager.startGame(); reply(sender, "<green>Hra spuštěna.") }
            }
            "forcestop" -> admin(sender) {
                plugin.gameManager.forceStop()
                reply(sender, "<green>Hra ukončena.")
            }
            "reload" -> admin(sender) {
                plugin.configManager.load()
                reply(sender, "<green>Config načten. <gray>(Databáze a změna world se projeví až po restartu.)")
            }
            else -> reply(sender, "<gray>Použití: <white>/santa <yellow>stats [hráč]<gray>, <yellow>top [wins|presents|grinch|games]<gray>, <yellow>spectate" +
                if (isAdmin(sender)) "<gray>, <yellow>forcestart<gray>, <yellow>forcestop<gray>, <yellow>reload" else "")
        }
        return true
    }

    private fun reply(sender: CommandSender, text: String) = sender.sendMessage(Msg.prefixed(text))

    private fun admin(sender: CommandSender, block: () -> Unit) {
        if (!isAdmin(sender)) reply(sender, "<red>Na to nemáš oprávnění.") else block()
    }

    private fun spectate(sender: CommandSender) {
        val player = sender as? Player ?: return reply(sender, "<red>Jen pro hráče.")
        if (plugin.gameManager.status != Status.WAITING) return reply(sender, "<red>Roli lze měnit jen v lobby.")
        plugin.gameManager.changeTeam(player)
        reply(sender, "<gray>Role změněna.")
    }

    private fun stats(sender: CommandSender, target: String?) {
        val db = plugin.database
        val future = when {
            target != null -> db.loadByName(target)
            sender is Player -> db.loadByUuid(sender.uniqueId)
            else -> return reply(sender, "<red>Zadej jméno hráče.")
        }
        future.thenAccept { profile ->
            plugin.server.scheduler.runTask(plugin, Runnable {
                if (profile == null) {
                    reply(sender, "<red>Žádná data o hráči.")
                } else {
                    reply(
                        sender,
                        "<yellow>${Msg.esc(profile.name)} <dark_gray>| <gray>Výhry: <green>${profile.wins} <gray>Prohry: <red>${profile.lose} " +
                            "<gray>Hry: <white>${profile.games_played} <gray>Dárky: <gold>${profile.present_delivered} <gray>Grinch: <green>${profile.grinch_killed}"
                    )
                }
            })
        }
    }

    private fun top(sender: CommandSender, category: String) {
        plugin.database.topAsync(category, 10).thenAccept { list ->
            plugin.server.scheduler.runTask(plugin, Runnable {
                if (list.isEmpty()) {
                    reply(sender, "<red>Žebříček je prázdný.")
                    return@Runnable
                }
                reply(sender, "<gold><bold>Žebříček <gray>(${Msg.esc(category)})")
                list.forEachIndexed { i, p -> sender.sendMessage(Msg.parse(" <yellow>${i + 1}. <white>${Msg.esc(p.name)} <dark_gray>- <gold>${value(p, category)}")) }
            })
        }
    }

    private fun value(p: PlayerProfile, category: String): Int = when (category.lowercase()) {
        "presents", "gifts", "present_delivered" -> p.present_delivered
        "grinch", "grinch_killed" -> p.grinch_killed
        "games", "games_played" -> p.games_played
        else -> p.wins
    }

    override fun tabComplete(sender: CommandSender, alias: String, args: Array<out String>): List<String> {
        if (args.size == 1) {
            val base = mutableListOf("stats", "top", "spectate")
            if (isAdmin(sender)) base += listOf("forcestart", "forcestop", "reload")
            return base.filter { it.startsWith(args[0], true) }
        }
        if (args.size == 2 && args[0].equals("top", true)) {
            return listOf("wins", "presents", "grinch", "games").filter { it.startsWith(args[1], true) }
        }
        return emptyList()
    }
}
