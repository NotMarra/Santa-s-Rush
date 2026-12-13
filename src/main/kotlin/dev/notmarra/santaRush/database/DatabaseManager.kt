package dev.notmarra.santaRush.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.models.PlayerProfile
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.function.Supplier

/**
 * Plugin je bezstavový: do DB se nikdy nic "nenačítá do cache".
 * Zapisují se jen přírůstky (upsert wins = wins + ?), takže se nic nepřepíše ani při více instancích.
 * Paper má v sobě sqlite i mysql driver, stačí přibalit HikariCP.
 */
class DatabaseManager(private val plugin: SantaRush) {
    private var ds: HikariDataSource? = null
    private var mysql = false
    private val table = "santarush_players"
    private val executor = Executor { plugin.server.scheduler.runTaskAsynchronously(plugin, it) }

    val connected: Boolean get() = ds != null

    fun connect() {
        val cfg = plugin.configManager.config.database
        if (!cfg.enabled) {
            plugin.log.warn("Databáze je vypnutá, statistiky se nebudou ukládat.")
            return
        }
        try {
            val hc = HikariConfig()
            hc.poolName = "SantaRush"
            if (cfg.type.equals("mysql", true) || cfg.type.equals("mariadb", true)) {
                mysql = true
                hc.jdbcUrl = "jdbc:mysql://${cfg.host}:${cfg.port}/${cfg.database}?useSSL=${cfg.useSsl}&characterEncoding=utf8"
                hc.username = cfg.user
                hc.password = cfg.password
                hc.maximumPoolSize = cfg.poolSize
            } else {
                mysql = false
                val file = File(plugin.dataFolder, cfg.file)
                hc.jdbcUrl = "jdbc:sqlite:${file.absolutePath}"
                hc.maximumPoolSize = 1
            }
            val source = HikariDataSource(hc)
            source.connection.use { c ->
                c.createStatement().use {
                    it.executeUpdate(
                        """
                        CREATE TABLE IF NOT EXISTS $table (
                            uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                            name VARCHAR(16) NOT NULL,
                            wins INT NOT NULL DEFAULT 0,
                            lose INT NOT NULL DEFAULT 0,
                            games_played INT NOT NULL DEFAULT 0,
                            present_delivered INT NOT NULL DEFAULT 0,
                            grinch_killed INT NOT NULL DEFAULT 0
                        )
                        """.trimIndent()
                    )
                }
            }
            ds = source
            plugin.log.info("Databáze připojena (${if (mysql) "mysql" else "sqlite"}).")
        } catch (e: Exception) {
            plugin.log.severe("Připojení k databázi selhalo: ${e.message}")
            ds = null
        }
    }

    fun close() {
        ds?.close()
        ds = null
    }

    private fun upsertSql(): String =
        if (mysql) {
            "INSERT INTO $table (uuid,name,wins,lose,games_played,present_delivered,grinch_killed) VALUES (?,?,?,?,?,?,?) " +
                "ON DUPLICATE KEY UPDATE name=VALUES(name), wins=wins+VALUES(wins), lose=lose+VALUES(lose), " +
                "games_played=games_played+VALUES(games_played), present_delivered=present_delivered+VALUES(present_delivered), " +
                "grinch_killed=grinch_killed+VALUES(grinch_killed)"
        } else {
            "INSERT INTO $table (uuid,name,wins,lose,games_played,present_delivered,grinch_killed) VALUES (?,?,?,?,?,?,?) " +
                "ON CONFLICT(uuid) DO UPDATE SET name=excluded.name, wins=wins+excluded.wins, lose=lose+excluded.lose, " +
                "games_played=games_played+excluded.games_played, present_delivered=present_delivered+excluded.present_delivered, " +
                "grinch_killed=grinch_killed+excluded.grinch_killed"
        }

    /** Přičte přírůstky hráčům (PlayerProfile se tu používá jako "delta"). Blokující – nevolat z main threadu. */
    fun addStatsBlocking(deltas: Collection<PlayerProfile>) {
        val source = ds ?: return
        if (deltas.isEmpty()) return
        try {
            source.connection.use { c ->
                c.prepareStatement(upsertSql()).use { ps ->
                    for (d in deltas) {
                        ps.setString(1, d.uuid.toString())
                        ps.setString(2, d.name)
                        ps.setInt(3, d.wins)
                        ps.setInt(4, d.lose)
                        ps.setInt(5, d.games_played)
                        ps.setInt(6, d.present_delivered)
                        ps.setInt(7, d.grinch_killed)
                        ps.addBatch()
                    }
                    ps.executeBatch()
                }
            }
            plugin.log.debug("Uloženo ${deltas.size} záznamů do DB")
        } catch (e: Exception) {
            plugin.log.severe("Zápis statistik selhal: ${e.message}")
        }
    }

    fun addStatsAsync(deltas: Collection<PlayerProfile>) {
        val copy = deltas.toList()
        if (copy.isEmpty()) return
        if (!plugin.isEnabled) {
            addStatsBlocking(copy)
            return
        }
        CompletableFuture.runAsync(Runnable { addStatsBlocking(copy) }, executor)
    }

    fun loadByUuid(uuid: UUID): CompletableFuture<PlayerProfile?> = queryOne("uuid", uuid.toString())
    fun loadByName(name: String): CompletableFuture<PlayerProfile?> = queryOne("LOWER(name)", name.lowercase())

    private fun queryOne(column: String, value: String): CompletableFuture<PlayerProfile?> =
        CompletableFuture.supplyAsync(Supplier {
            val source = ds ?: return@Supplier null
            try {
                source.connection.use { c ->
                    c.prepareStatement("SELECT * FROM $table WHERE $column = ? LIMIT 1").use { ps ->
                        ps.setString(1, value)
                        ps.executeQuery().use { rs -> if (rs.next()) map(rs) else null }
                    }
                }
            } catch (e: Exception) {
                plugin.log.severe("Čtení statistik selhalo: ${e.message}")
                null
            }
        }, executor)

    fun topAsync(category: String, limit: Int = 10): CompletableFuture<List<PlayerProfile>> {
        val column = when (category.lowercase()) {
            "presents", "gifts", "present_delivered" -> "present_delivered"
            "grinch", "grinch_killed" -> "grinch_killed"
            "games", "games_played" -> "games_played"
            else -> "wins"
        }
        return CompletableFuture.supplyAsync(Supplier {
            val source = ds ?: return@Supplier emptyList<PlayerProfile>()
            try {
                source.connection.use { c ->
                    c.prepareStatement("SELECT * FROM $table ORDER BY $column DESC, name ASC LIMIT ?").use { ps ->
                        ps.setInt(1, limit)
                        ps.executeQuery().use { rs ->
                            val out = ArrayList<PlayerProfile>()
                            while (rs.next()) out.add(map(rs))
                            out
                        }
                    }
                }
            } catch (e: Exception) {
                plugin.log.severe("Čtení žebříčku selhalo: ${e.message}")
                emptyList()
            }
        }, executor)
    }

    private fun map(rs: java.sql.ResultSet) = PlayerProfile(
        uuid = UUID.fromString(rs.getString("uuid")),
        name = rs.getString("name"),
        wins = rs.getInt("wins"),
        lose = rs.getInt("lose"),
        games_played = rs.getInt("games_played"),
        present_delivered = rs.getInt("present_delivered"),
        grinch_killed = rs.getInt("grinch_killed"),
    )
}
