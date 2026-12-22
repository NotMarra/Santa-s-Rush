package dev.notmarra.santaRush.utils.config

import dev.notmarra.santaRush.SantaRush
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.yaml.NodeStyle
import org.spongepowered.configurate.yaml.YamlConfigurationLoader
import java.io.File

class ConfigManager(private val plugin: SantaRush) {
    private val configFile = File(plugin.dataFolder, "config.yml")
    private lateinit var loader: YamlConfigurationLoader

    lateinit var config: MainConfig
        private set

    init {
        load()
    }

    fun load() {
        if (!plugin.dataFolder.exists()) plugin.dataFolder.mkdirs()

        if (!configFile.exists()) plugin.saveResource("config.yml", false)

        loader = YamlConfigurationLoader.builder()
            .path(configFile.toPath())
            .nodeStyle(NodeStyle.BLOCK)
            .build()

        try {
            val root = loader.load()
            config = loadConfig(root)
            plugin.log.info("Načten config.yml (${config.spawnPoints.size} spawnů, ${config.giftsSpawn.size} míst pro dárky, ${config.deliveryPoints.size} míst pro doručení)")
        } catch (e: Exception) {
            plugin.log.severe("Nepodařilo se načíst config.yml, používám výchozí hodnoty: ${e.message}")
            config = MainConfig()
        }
    }

    private fun loadConfig(root: ConfigurationNode): MainConfig {
        val defaults = MainConfig()
        val game = root.node("game")
        val points = root.node("points")
        val grinch = root.node("grinch")
        val database = root.node("database")
        val network = root.node("network")
        val mega = root.node("mega")
        val info = root.node("info")
        val voting = root.node("voting")

        return MainConfig(
            debug = root.node("debug").getBoolean(defaults.debug),
            world = root.node("world").getString(defaults.world),
            lobby = parsePosition(root.node("lobby"), defaults.lobby),
            spawnPoints = parsePositions(root.node("spawnPoints")),
            giftsSpawn = parsePositions(root.node("giftsSpawn")),
            deliveryPoints = parsePositions(root.node("deliveryPoints")),
            game = GameSettings(
                minPlayers = game.node("minPlayers").getInt(defaults.game.minPlayers),
                countdown = game.node("countdown").getInt(defaults.game.countdown),
                fullCountdown = game.node("fullCountdown").getInt(defaults.game.fullCountdown),
                gameDuration = game.node("gameDuration").getInt(defaults.game.gameDuration),
                endingSeconds = game.node("endingSeconds").getInt(defaults.game.endingSeconds),
                maxCarry = game.node("maxCarry").getInt(defaults.game.maxCarry),
                maxGiftsOnMap = game.node("maxGiftsOnMap").getInt(defaults.game.maxGiftsOnMap),
                giftRespawnSeconds = game.node("giftRespawnSeconds").getInt(defaults.game.giftRespawnSeconds),
                giftScalingBasePlayers = game.node("giftScalingBasePlayers").getInt(defaults.game.giftScalingBasePlayers).coerceAtLeast(1),
                giftsPerExtraPlayer = game.node("giftsPerExtraPlayer").getDouble(defaults.game.giftsPerExtraPlayer),
                maxGiftsCap = game.node("maxGiftsCap").getInt(defaults.game.maxGiftsCap).coerceAtLeast(1),
                giftRespawnMinSeconds = game.node("giftRespawnMinSeconds").getInt(defaults.game.giftRespawnMinSeconds).coerceAtLeast(1),
                pickupRadius = game.node("pickupRadius").getDouble(defaults.game.pickupRadius),
                deliveryRadius = game.node("deliveryRadius").getDouble(defaults.game.deliveryRadius),
                snowballDamage = game.node("snowballDamage").getDouble(defaults.game.snowballDamage),
                snowballStart = game.node("snowballStart").getInt(defaults.game.snowballStart),
                snowballMax = game.node("snowballMax").getInt(defaults.game.snowballMax),
                snowballRefillSeconds = game.node("snowballRefillSeconds").getInt(defaults.game.snowballRefillSeconds),
                respawnProtectionSeconds = game.node("respawnProtectionSeconds").getInt(defaults.game.respawnProtectionSeconds),
                activeDeliveryPoints = game.node("activeDeliveryPoints").getInt(defaults.game.activeDeliveryPoints).coerceAtLeast(1),
                deliveryRotateSeconds = game.node("deliveryRotateSeconds").getInt(defaults.game.deliveryRotateSeconds).coerceAtLeast(0),
                moveAfterDelivery = game.node("moveAfterDelivery").getBoolean(defaults.game.moveAfterDelivery),
            ),
            points = PointsSettings(
                delivery = points.node("delivery").getInt(defaults.points.delivery),
                death = points.node("death").getInt(defaults.points.death),
                grinchKillsPlayer = points.node("grinchKillsPlayer").getInt(defaults.points.grinchKillsPlayer),
                killGrinch = points.node("killGrinch").getInt(defaults.points.killGrinch),
                playerKill = points.node("playerKill").getInt(defaults.points.playerKill),
            ),
            grinch = GrinchSettings(
                enabled = grinch.node("enabled").getBoolean(defaults.grinch.enabled),
                health = grinch.node("health").getDouble(defaults.grinch.health),
                damage = grinch.node("damage").getDouble(defaults.grinch.damage),
                speed = grinch.node("speed").getDouble(defaults.grinch.speed),
                scale = grinch.node("scale").getDouble(defaults.grinch.scale),
                firstSpawnSeconds = grinch.node("firstSpawnSeconds").getInt(defaults.grinch.firstSpawnSeconds),
                respawnSeconds = grinch.node("respawnSeconds").getInt(defaults.grinch.respawnSeconds),
                spawnPoints = parsePositions(grinch.node("spawnPoints")),
            ),
            database = DatabaseSettings(
                enabled = database.node("enabled").getBoolean(defaults.database.enabled),
                type = database.node("type").getString(defaults.database.type),
                file = database.node("file").getString(defaults.database.file),
                host = database.node("host").getString(defaults.database.host),
                port = database.node("port").getInt(defaults.database.port),
                database = database.node("database").getString(defaults.database.database),
                user = database.node("user").getString(defaults.database.user),
                password = database.node("password").getString(defaults.database.password),
                poolSize = database.node("poolSize").getInt(defaults.database.poolSize),
                useSsl = database.node("useSsl").getBoolean(defaults.database.useSsl),
            ),
            network = NetworkSettings(
                lobbyServer = network.node("lobbyServer").getString(defaults.network.lobbyServer),
                shutdownAfterGame = network.node("shutdownAfterGame").getBoolean(defaults.network.shutdownAfterGame),
            ),
            mega = MegaSettings(
                enabled = mega.node("enabled").getBoolean(defaults.mega.enabled),
                onPlayerKill = mega.node("onPlayerKill").getBoolean(defaults.mega.onPlayerKill),
                onGrinchKill = mega.node("onGrinchKill").getBoolean(defaults.mega.onGrinchKill),
                maxStack = mega.node("maxStack").getInt(defaults.mega.maxStack).coerceIn(1, 64),
                rainSeconds = mega.node("rainSeconds").getInt(defaults.mega.rainSeconds).coerceAtLeast(1),
                rainRadius = mega.node("rainRadius").getDouble(defaults.mega.rainRadius).coerceAtLeast(0.5),
                ballsPerPulse = mega.node("ballsPerPulse").getInt(defaults.mega.ballsPerPulse).coerceIn(1, 20),
                rainDamage = mega.node("rainDamage").getDouble(defaults.mega.rainDamage),
                protectedPlayersIgnored = mega.node("protectedPlayersIgnored").getBoolean(defaults.mega.protectedPlayersIgnored),
                ignoreCovered = mega.node("ignoreCovered").getBoolean(defaults.mega.ignoreCovered),
            ),
            info = InfoSettings(
                creators = parseStrings(info.node("creators"), defaults.info.creators),
                mapBuilders = parseStrings(info.node("mapBuilders"), defaults.info.mapBuilders),
            ),
            voting = VotingSettings(
                enabled = voting.node("enabled").getBoolean(defaults.voting.enabled),
                closeSeconds = voting.node("closeSeconds").getInt(defaults.voting.closeSeconds).coerceAtLeast(0),
            ),
        )
    }

    /** Seznam textů; když klíč v configu chybí, použijí se výchozí hodnoty. */
    fun parseStrings(node: ConfigurationNode, default: List<String>): List<String> {
        if (node.virtual()) return default
        if (node.isList) return node.childrenList().mapNotNull { it.string?.takeIf { s -> s.isNotBlank() } }
        return node.string?.takeIf { it.isNotBlank() }?.let { listOf(it) } ?: default
    }

    fun parsePositions(node: ConfigurationNode): List<Position> {
        if (!node.isList) return emptyList()
        return node.childrenList().mapNotNull { parsePositionOrNull(it) }
    }

    private fun parsePositionOrNull(node: ConfigurationNode): Position? {
        if (node.virtual()) return null
        val hasCoordinates = node.hasChild("x") || node.hasChild("y") || node.hasChild("z")
        if (!hasCoordinates) return null
        return parsePosition(node, Position())
    }

    private fun parsePosition(node: ConfigurationNode, defaults: Position): Position = Position(
        x = node.node("x").getDouble(defaults.x),
        y = node.node("y").getDouble(defaults.y),
        z = node.node("z").getDouble(defaults.z),
        yaw = node.node("yaw").getFloat(defaults.yaw),
        pitch = node.node("pitch").getFloat(defaults.pitch),
    )
}
