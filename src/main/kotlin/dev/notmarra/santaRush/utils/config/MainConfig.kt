package dev.notmarra.santaRush.utils.config

import org.bukkit.Location
import org.bukkit.World
import org.spongepowered.configurate.objectmapping.ConfigSerializable

@ConfigSerializable
data class MainConfig(
    val debug: Boolean = false,
    val world: String = "world",
    val lobby: Position = Position(),
    val spawnPoints: List<Position> = listOf(),
    val giftsSpawn: List<Position> = listOf(),
    val deliveryPoints: List<Position> = listOf(),
    val game: GameSettings = GameSettings(),
    val points: PointsSettings = PointsSettings(),
    val grinch: GrinchSettings = GrinchSettings(),
    val database: DatabaseSettings = DatabaseSettings(),
    val network: NetworkSettings = NetworkSettings(),
)

@ConfigSerializable
data class Position(
    val x: Double = 0.5,
    val y: Double = 64.0,
    val z: Double = 0.5,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
) {
    fun toLocation(world: World): Location = Location(world, x, y, z, yaw, pitch)
}

@ConfigSerializable
data class GameSettings(
    val minPlayers: Int = 2,
    val countdown: Int = 60,
    val fullCountdown: Int = 10,
    val gameDuration: Int = 300,
    val endingSeconds: Int = 15,
    val maxCarry: Int = 2,
    val maxGiftsOnMap: Int = 6,
    val giftRespawnSeconds: Int = 6,
    val pickupRadius: Double = 1.6,
    val deliveryRadius: Double = 2.2,
    val snowballDamage: Double = 4.0,
    val snowballStart: Int = 8,
    val snowballMax: Int = 16,
    val snowballRefillSeconds: Int = 3,
    val respawnProtectionSeconds: Int = 3,
)

@ConfigSerializable
data class PointsSettings(
    val delivery: Int = 1,
    val death: Int = -2,
    val grinchKillsPlayer: Int = -1,
    val killGrinch: Int = 5,
    val playerKill: Int = 0,
)

@ConfigSerializable
data class GrinchSettings(
    val enabled: Boolean = true,
    val health: Double = 100.0,
    val damage: Double = 4.0,
    val speed: Double = 0.28,
    val scale: Double = 1.3,
    val firstSpawnSeconds: Int = 15,
    val respawnSeconds: Int = 20,
    val spawnPoints: List<Position> = listOf(),
)

@ConfigSerializable
data class DatabaseSettings(
    val enabled: Boolean = true,
    val type: String = "sqlite",          // sqlite | mysql | mariadb
    val file: String = "santarush.db",    // jen sqlite
    val host: String = "localhost",
    val port: Int = 3306,
    val database: String = "santarush",
    val user: String = "root",
    val password: String = "",
    val poolSize: Int = 6,
    val useSsl: Boolean = false,
)

@ConfigSerializable
data class NetworkSettings(
    val lobbyServer: String = "",             // název serveru v proxy (Velocity/Bungee); prázdné = nikam neposílat
    val shutdownAfterGame: Boolean = false,   // bezstavový režim: po hře se server vypne (restart řeší orchestrátor)
)
