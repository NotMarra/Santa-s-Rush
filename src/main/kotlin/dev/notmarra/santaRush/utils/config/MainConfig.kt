package dev.notmarra.santaRush.utils.config

import org.bukkit.Location
import org.bukkit.World
import org.spongepowered.configurate.objectmapping.ConfigSerializable

@ConfigSerializable
data class MainConfig (
    val debug: Boolean = false,
    val world: String = "world",
    val lobby: Position = Position(),
    val spawnPoints: List<Position> = listOf(),
    val giftsSpawn: List<Position> = listOf(),
    val deliveryPoints: List<Position> = listOf(),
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