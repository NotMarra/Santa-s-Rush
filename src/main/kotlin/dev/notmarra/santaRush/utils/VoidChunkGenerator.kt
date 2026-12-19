package dev.notmarra.santaRush.utils

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.generator.ChunkGenerator
import java.util.Random

/** Generátor prázdných chunků – hotové mapy se načtou z regionů, všechno ostatní je void. */
class VoidChunkGenerator : ChunkGenerator() {
    override fun getFixedSpawnLocation(world: World, random: Random): Location = Location(world, 0.5, 64.0, 0.5)
}
