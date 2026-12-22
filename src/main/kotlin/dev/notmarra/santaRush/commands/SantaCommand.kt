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
    "/santarush <stats|top|spectate|vote|forcestart|forcestop|reload>",
    listOf("santa")
) {
    private fun isAdmin(s: CommandSender) = s.hasPermission("santarush.admin")

    override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean {
        when (args.firstOrNull()?.lowercase()) {
            "stats" -> stats(sender, args.getOrNull(1))
            "top" -> top(sender, args.getOrNull(1) ?: "wins")
            "spectate" -> spectate(sender)
            "vote" -> vote(sender, args.getOrNull(1))
            "forcestart" -> admin(sender) {
                if (!plugin.gameManager.requestForceStart()) reply(sender, "<#e1254d>Hru lze spustit jen v lobby.")
                else reply(sender, "<green>Start vynucen. <#D9D0D0>Hra začne, jakmile se načte mapa.")
            }
            "forcestop" -> admin(sender) {
                plugin.gameManager.forceStop()
                reply(sender, "<green>Hra ukončena.")
            }
            "reload" -> admin(sender) {
                plugin.configManager.load()
                plugin.maps.load()
                reply(sender, "<green>Config načten. <#D9D0D0>(Databáze a změna world se projeví až po restartu.)")
            }
            else -> reply(sender, "<#D9D0D0>Použití: <white>/santa <yellow>stats [hráč]<#D9D0D0>, <yellow>top [wins|presents|grinch|games]<#D9D0D0>, <yellow>spectate" +
                if (isAdmin(sender)) "<#D9D0D0>, <yellow>forcestart<#D9D0D0>, <yellow>forcestop<#D9D0D0>, <yellow>reload" else "")
        }
        return true
    }

    private fun reply(sender: CommandSender, text: String) = sender.sendMessage(Msg.prefixed(text))

    private fun admin(sender: CommandSender, block: () -> Unit) {
        if (!isAdmin(sender)) reply(sender, "<#e1254d>Na to nemáš oprávnění.") else block()
    }

    private fun vote(sender: CommandSender, mapId: String?) {
        val player = sender as? Player ?: return reply(sender, "<#e1254d>Jen pro hráče.")
        if (mapId == null) plugin.maps.openGui(player)
        else plugin.maps.vote(player, plugin.maps.maps.keys.firstOrNull { it.equals(mapId, true) } ?: mapId)
    }

    private fun spectate(sender: CommandSender) {
        val player = sender as? Player ?: return reply(sender, "<#e1254d>Jen pro hráče.")
        if (plugin.gameManager.status != Status.WAITING) return reply(sender, "<#e1254d>Roli lze měnit jen v lobby.")
        plugin.gameManager.changeTeam(player)
        reply(sender, "<#D9D0D0>Role změněna.")
    }

    private fun stats(sender: CommandSender, target: String?) {
        val db = plugin.database
        val future = when {
            target != null -> db.loadByName(target)
            sender is Player -> db.loadByUuid(sender.uniqueId)
            else -> return reply(sender, "<#e1254d>Zadej jméno hráče.")
        }
        future.thenAccept { profile ->
            plugin.server.scheduler.runTask(plugin, Runnable {
                if (profile == null) {
                    reply(sender, "<#e1254d>Žádná data o hráči.")
                } else {
                    reply(
                        sender,
                        "<yellow>${Msg.esc(profile.name)} <#D9D0D0>| <#D9D0D0>Výhry: <green>${profile.wins} <#D9D0D0>Prohry: <#e1254d>${profile.lose} " +
                            "<#D9D0D0>Hry: <white>${profile.games_played} <#D9D0D0>Dárky: <gold>${profile.present_delivered} <#D9D0D0>Grinch: <green>${profile.grinch_killed}"
                    )
                }
            })
        }
    }

    private fun top(sender: CommandSender, category: String) {
        plugin.database.topAsync(category, 10).thenAccept { list ->
            plugin.server.scheduler.runTask(plugin, Runnable {
                if (list.isEmpty()) {
                    reply(sender, "<#e1254d>Žebříček je prázdný.")
                    return@Runnable
                }
                reply(sender, "<gold><bold>Žebříček <#D9D0D0>(${Msg.esc(category)})")
                list.forEachIndexed { i, p -> sender.sendMessage(Msg.parse(" <yellow>${i + 1}. <white>${Msg.esc(p.name)} <#D9D0D0>- <gold>${value(p, category)}")) }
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
            val base = mutableListOf("stats", "top", "spectate", "vote")
            if (isAdmin(sender)) base += listOf("forcestart", "forcestop", "reload")
            return base.filter { it.startsWith(args[0], true) }
        }
        if (args.size == 2 && args[0].equals("vote", true)) {
            return plugin.maps.maps.keys.filter { it.startsWith(args[1], true) }
        }
        if (args.size == 2 && args[0].equals("top", true)) {
            return listOf("wins", "presents", "grinch", "games").filter { it.startsWith(args[1], true) }
        }
        return emptyList()
    }
}
