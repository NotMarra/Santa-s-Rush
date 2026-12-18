package dev.notmarra.santaRush

import dev.notmarra.santaRush.commands.SantaCommand
import dev.notmarra.santaRush.database.DatabaseManager
import dev.notmarra.santaRush.events.GameListener
import dev.notmarra.santaRush.events.JoinEvent
import dev.notmarra.santaRush.events.MegaSnowball
import dev.notmarra.santaRush.events.QuitEvent
import dev.notmarra.santaRush.events.ServerReady
import dev.notmarra.santaRush.events.SnowballThrow
import dev.notmarra.santaRush.managers.GameManager
import dev.notmarra.santaRush.managers.MapManager
import dev.notmarra.santaRush.utils.SantaLogger
import dev.notmarra.santaRush.utils.config.ConfigManager
import org.bukkit.plugin.java.JavaPlugin

class SantaRush : JavaPlugin() {
    lateinit var configManager: ConfigManager
        private set
    lateinit var database: DatabaseManager
        private set
    lateinit var maps: MapManager
        private set
    lateinit var gameManager: GameManager
        private set
    lateinit var snowballs: SnowballThrow
        private set
    lateinit var mega: MegaSnowball
        private set

    val log = SantaLogger(this)

    override fun onEnable() {
        log.info("Initializing managers")
        configManager = ConfigManager(this)
        database = DatabaseManager(this).also { it.connect() }
        maps = MapManager(this)
        maps.load()
        maps.cleanupLeftovers()
        gameManager = GameManager(this)
        snowballs = SnowballThrow(this)
        mega = MegaSnowball(this)

        log.info("Initializing listeners")
        val pm = server.pluginManager
        pm.registerEvents(ServerReady(this), this)
        pm.registerEvents(JoinEvent(this), this)
        pm.registerEvents(QuitEvent(this), this)
        pm.registerEvents(snowballs, this)
        pm.registerEvents(mega, this)
        pm.registerEvents(maps, this)
        pm.registerEvents(GameListener(this), this)

        server.messenger.registerOutgoingPluginChannel(this, "BungeeCord")
        server.commandMap.register("santarush", SantaCommand(this))

        // plugin načtený za běhu (např. /reload) – ServerLoadEvent už neproběhne
        // (úloha poběží až v prvním ticku; při normálním startu už ServerLoadEvent hru spustil)
        server.scheduler.runTask(this, Runnable {
            if (gameManager.status == dev.notmarra.santaRush.enums.Status.STARTING) gameManager.run()
        })

        log.info("Santa Rush is enabled and ready")
    }

    override fun onDisable() {
        if (::gameManager.isInitialized) gameManager.shutdown()
        if (::database.isInitialized) database.close()
        log.info("Santa Rush is disabled")
    }
}
