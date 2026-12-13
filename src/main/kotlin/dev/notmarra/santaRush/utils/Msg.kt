package dev.notmarra.santaRush.utils

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.time.Duration

/**
 * Pomocník pro zprávy (MiniMessage). Jména hráčů vždy prohánět přes [esc].
 * Pozor: Minecraft font nemá barevná emoji – používáme jen běžné symboly (❄ ★ ☠ ⚠).
 */
object Msg {
    private val mm = MiniMessage.miniMessage()
    const val PREFIX = "<gradient:#ee4c3c:#e1254d:#2ecc71><bold>SantaRush</bold></gradient> <#A08A8A>»</#A08A8A> "

    fun parse(text: String): Component = mm.deserialize(text)
    fun prefixed(text: String): Component = mm.deserialize(PREFIX + text)
    fun esc(text: String): String = mm.escapeTags(text)
    fun broadcast(text: String) = Bukkit.broadcast(prefixed(text))

    fun plural(n: Int, one: String, few: String, many: String): String = when {
        n == 1 || n == -1 -> one
        n in 2..4 || n in -4..-2 -> few
        else -> many
    }

    fun points(n: Int) = plural(n, "bod", "body", "bodů")
    fun gifts(n: Int) = plural(n, "dárek", "dárky", "dárků")
    fun seconds(n: Int) = plural(n, "sekundu", "sekundy", "sekund")

    fun clock(totalSeconds: Int): String {
        val s = totalSeconds.coerceAtLeast(0)
        return "%02d:%02d".format(s / 60, s % 60)
    }
}

fun Player.say(text: String) = sendMessage(Msg.prefixed(text))

fun Player.titleMsg(main: String, sub: String = "", fadeInMs: Long = 200, stayMs: Long = 1500, fadeOutMs: Long = 300) {
    showTitle(
        Title.title(
            Msg.parse(main),
            Msg.parse(sub),
            Title.Times.times(Duration.ofMillis(fadeInMs), Duration.ofMillis(stayMs), Duration.ofMillis(fadeOutMs))
        )
    )
}
