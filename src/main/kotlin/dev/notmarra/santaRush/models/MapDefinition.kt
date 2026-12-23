package dev.notmarra.santaRush.models

import dev.notmarra.santaRush.utils.config.Position
import org.bukkit.Material
import org.bukkit.World
import java.io.File

/**
 * Popis jedné mapy (plugins/SantaRush/maps/<id>/map.yml).
 * Souřadnice jsou vždy vůči světu dané mapy.
 * [folder] == null znamená "legacy" mapu: arénou je svět z config.yml a souřadnice jsou v config.yml.
 */
data class MapDefinition(
    val id: String,
    val displayName: String,
    val builders: List<String>,
    val icon: Material,
    val spawnPoints: List<Position>,
    val giftsSpawn: List<Position>,
    val deliveryPoints: List<Position>,
    val grinchSpawnPoints: List<Position>,
    val activeDeliveryPoints: Int,
    val maxGiftsOnMap: Int,
    val deliveryRotateSeconds: Int,
    val moveAfterDelivery: Boolean,
    val time: Long,
    val folder: File?,        // složka mapy (obsahuje map.yml); null = legacy
    val source: File?,        // složka s daty světa (region/, entities/, poi/)
    val voidWorld: Boolean,   // chybějící chunky jsou prázdné (void) místo vanilla terénu
)

/** Právě používaná aréna: mapa + načtený svět (dočasná kopie, která se po hře smaže). */
class Arena(val map: MapDefinition, val world: World, val temporary: Boolean)
