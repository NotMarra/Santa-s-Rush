package dev.notmarra.santaRush.managers

import dev.notmarra.santaRush.SantaRush
import dev.notmarra.santaRush.enums.Status
import dev.notmarra.santaRush.enums.Teams
import dev.notmarra.santaRush.models.Arena
import dev.notmarra.santaRush.models.MapDefinition
import dev.notmarra.santaRush.utils.Msg
import dev.notmarra.santaRush.utils.VoidChunkGenerator
import dev.notmarra.santaRush.utils.say
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.spongepowered.configurate.yaml.YamlConfigurationLoader
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

/**
 * Mapy + hlasování.
 *
 * Každá mapa je složka se světem v plugins/SantaRush/maps/<id>/ (level.dat, region, entities, ... + map.yml).
 * Před hrou se vybraná mapa zkopíruje do dočasného světa, ten se načte a po hře se zase smaže.
 * Armor standy (a ostatní entity) jsou součástí světa, takže se zkopírují s ním.
 */
class MapManager(private val plugin: SantaRush) : Listener {
    private val config get() = plugin.configManager.config
    private val gm get() = plugin.gameManager
    private val mapsDir = File(plugin.dataFolder, "maps")
    private val voteItemKey = NamespacedKey(plugin, "map_vote")
    private val counter = AtomicInteger()

    var maps: Map<String, MapDefinition> = emptyMap()
        private set

    private val votes = ConcurrentHashMap<UUID, String>()
    private val failed = mutableSetOf<String>()

    companion object {
        const val VOTE_SLOT = 2
        const val ARENA_PREFIX = "santarush_arena_"
        private val DATA_DIRS = listOf("region", "entities", "poi")
    }

    // ------------------------------------------------------------------
    // načítání map
    // ------------------------------------------------------------------

    fun load() {
        if (!mapsDir.exists()) {
            mapsDir.mkdirs()
            try { plugin.saveResource("maps/_example/map.yml", false) } catch (_: Exception) {}
        }
        failed.clear()
        val found = LinkedHashMap<String, MapDefinition>()
        mapsDir.listFiles { f -> f.isDirectory && !f.name.startsWith("_") }
            ?.sortedBy { it.name }
            ?.forEach { dir -> parse(dir)?.let { found[it.id] = it } }
        maps = found
        votes.entries.removeIf { it.value !in maps }

        if (maps.isEmpty()) plugin.log.warn("Ve složce maps/ není žádná použitelná mapa – používám svět '${config.world}' a souřadnice z config.yml.")
        else plugin.log.info("Načteno map: ${maps.size} (${maps.keys.joinToString(", ")})")
    }

    private fun parse(dir: File): MapDefinition? {
        val file = File(dir, "map.yml")
        if (!file.exists()) return null
        val source = resolveSource(dir)
        if (source == null) {
            plugin.log.warn("Mapa '${dir.name}': nenašel jsem složku region/ (ani dimensions/minecraft/overworld/region/). Přeskakuji.")
            return null
        }
        return try {
            val root = YamlConfigurationLoader.builder().path(file.toPath()).build().load()
            val cm = plugin.configManager
            val g = config.game

            val spawns = cm.parsePositions(root.node("spawnPoints"))
            if (spawns.isEmpty()) {
                plugin.log.warn("Mapa '${dir.name}': chybí spawnPoints. Přeskakuji.")
                return null
            }
            MapDefinition(
                id = dir.name,
                displayName = root.node("displayName").getString(dir.name) ?: dir.name,
                builders = cm.parseStrings(root.node("builders"), emptyList()),
                icon = Material.matchMaterial(root.node("icon").getString("FILLED_MAP") ?: "") ?: Material.FILLED_MAP,
                spawnPoints = spawns,
                giftsSpawn = cm.parsePositions(root.node("giftsSpawn")),
                deliveryPoints = cm.parsePositions(root.node("deliveryPoints")),
                grinchSpawnPoints = cm.parsePositions(root.node("grinchSpawnPoints")),
                activeDeliveryPoints = root.node("activeDeliveryPoints").getInt(g.activeDeliveryPoints).coerceAtLeast(1),
                maxGiftsOnMap = root.node("maxGiftsOnMap").getInt(g.maxGiftsOnMap).coerceAtLeast(1),
                deliveryRotateSeconds = root.node("deliveryRotateSeconds").getInt(g.deliveryRotateSeconds).coerceAtLeast(0),
                moveAfterDelivery = root.node("moveAfterDelivery").getBoolean(g.moveAfterDelivery),
                time = root.node("time").getLong(-1L),
                folder = dir,
                source = source,
                voidWorld = !(root.node("generator").getString("void") ?: "void").equals("normal", true),
            )
        } catch (e: Exception) {
            plugin.log.severe("Mapa '${dir.name}': nepodařilo se načíst map.yml: ${e.message}")
            null
        }
    }

    /**
     * Najde složku s daty světa. Podporuje: složku dimenze / starý svět (obsahuje region/)
     * a celý level Paperu 26.1+ (dimensions/minecraft/overworld/region/).
     */
    private fun resolveSource(dir: File): File? {
        if (File(dir, "region").isDirectory) return dir
        val overworld = File(dir, "dimensions/minecraft/overworld")
        if (File(overworld, "region").isDirectory) return overworld
        return null
    }

    /** Mapa pro instalace bez složky maps/ – svět a souřadnice z config.yml. */
    fun legacyMap(): MapDefinition {
        val c = config
        return MapDefinition(
            id = "default", displayName = "Aréna", builders = emptyList(), icon = Material.FILLED_MAP,
            spawnPoints = c.spawnPoints, giftsSpawn = c.giftsSpawn, deliveryPoints = c.deliveryPoints,
            grinchSpawnPoints = c.grinch.spawnPoints,
            activeDeliveryPoints = c.game.activeDeliveryPoints,
            maxGiftsOnMap = c.game.maxGiftsOnMap,
            deliveryRotateSeconds = c.game.deliveryRotateSeconds,
            moveAfterDelivery = c.game.moveAfterDelivery,
            time = -1L, folder = null, source = null, voidWorld = false,
        )
    }

    fun selectable(): List<MapDefinition> {
        if (maps.isEmpty()) return listOf(legacyMap())
        val list = maps.values.filter { it.id !in failed }
        if (list.isEmpty()) { failed.clear(); return maps.values.toList() }
        return list
    }

    fun markFailed(id: String) { failed += id }

    // ------------------------------------------------------------------
    // hlasování
    // ------------------------------------------------------------------

    fun votingEnabled(): Boolean = config.voting.enabled && maps.size > 1

    fun clearVotes() = votes.clear()

    fun voteCounts(): Map<String, Int> =
        votes.filter { (uuid, id) ->
            id in maps && Bukkit.getPlayer(uuid) != null && gm.get(uuid)?.team == Teams.PLAYER
        }.values.groupingBy { it }.eachCount()

    fun resolveWinner(): MapDefinition {
        val pool = selectable()
        if (pool.size == 1) return pool[0]
        val counts = voteCounts()
        val max = pool.maxOfOrNull { counts[it.id] ?: 0 } ?: 0
        val candidates = if (max > 0) pool.filter { (counts[it.id] ?: 0) == max } else pool
        return candidates.random()
    }

    fun vote(player: Player, id: String) {
        val def = maps[id]
        when {
            def == null -> player.say("<#e1254d>Taková mapa neexistuje.")
            !votingEnabled() -> player.say("<#D9D0D0>Hlasování o mapě není zapnuté.")
            gm.status != Status.WAITING || gm.voteClosed -> player.say("<#D9D0D0>Hlasování už skončilo.")
            gm.get(player)?.team != Teams.PLAYER -> player.say("<#D9D0D0>Diváci nehlasují.")
            else -> {
                val previous = votes.put(player.uniqueId, id)
                if (previous == id) player.say("<#D9D0D0>Pro mapu <yellow>${Msg.esc(def.displayName)}<#D9D0D0> už hlasuješ.")
                else player.say("<#D9D0D0>Hlasuješ pro mapu <yellow>${Msg.esc(def.displayName)}<#D9D0D0>.")
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 1f, 1.3f)
                refreshGuis()
            }
        }
    }

    // ---------- item + GUI ----------

    fun createVoteItem(): ItemStack {
        val item = ItemStack(Material.FILLED_MAP)
        item.editMeta { m ->
            m.displayName(Msg.parse("<!italic><aqua><bold>Hlasování o mapě"))
            m.lore(listOf(Msg.parse("<!italic><#D9D0D0>Klikni a vyber mapu, na které se bude hrát")))
            m.persistentDataContainer.set(voteItemKey, PersistentDataType.BYTE, 1)
        }
        return item
    }

    fun isVoteItem(item: ItemStack?): Boolean =
        item != null && item.type == Material.FILLED_MAP &&
            item.itemMeta?.persistentDataContainer?.has(voteItemKey, PersistentDataType.BYTE) == true

    fun handleVoteItem(player: Player, item: ItemStack?): Boolean {
        if (!isVoteItem(item)) return false
        openGui(player)
        return true
    }

    private class VoteHolder : InventoryHolder {
        private var inv: Inventory? = null
        val slots = HashMap<Int, String>()
        fun bind(i: Inventory) { inv = i }
        override fun getInventory(): Inventory = inv!!
    }

    fun openGui(player: Player) {
        if (!votingEnabled()) return player.say("<#D9D0D0>Hlasování o mapě není zapnuté.")
        if (gm.status != Status.WAITING || gm.voteClosed) return player.say("<#D9D0D0>Hlasování už skončilo.")
        val count = maps.size.coerceAtMost(28)
        val rows = (ceil(count / 7.0).toInt() + 2).coerceIn(3, 6)
        val holder = VoteHolder()
        val inv = Bukkit.createInventory(holder, rows * 9, Msg.parse("<dark_gray>Hlasování o mapě"))
        holder.bind(inv)
        render(holder, inv, player)
        player.openInventory(inv)
    }

    private fun render(holder: VoteHolder, inv: Inventory, player: Player) {
        inv.clear()
        holder.slots.clear()
        val counts = voteCounts()
        val mine = votes[player.uniqueId]
        maps.values.take(28).forEachIndexed { i, def ->
            val slot = 9 * (1 + i / 7) + 1 + i % 7
            holder.slots[slot] = def.id
            val n = counts[def.id] ?: 0
            val item = ItemStack(def.icon)
            item.editMeta { m ->
                m.displayName(Msg.parse("<!italic><yellow><bold>${Msg.esc(def.displayName)}"))
                val lore = mutableListOf<String>()
                if (def.builders.isNotEmpty()) lore += "<!italic><#D9D0D0>Autoři: <white>${def.builders.joinToString(", ") { Msg.esc(it) }}"
                lore += "<!italic><#D9D0D0>Hlasů: <green>$n"
                lore += ""
                lore += if (mine == def.id) "<!italic><green>✔ Tvůj hlas" else "<!italic><yellow>Klikni pro hlasování"
                m.lore(lore.map { Msg.parse(it) })
                if (mine == def.id) m.setEnchantmentGlintOverride(true)
            }
            inv.setItem(slot, item)
        }
    }

    private fun refreshGuis() {
        for (p in Bukkit.getOnlinePlayers()) {
            val top = p.openInventory.topInventory
            val holder = top.holder as? VoteHolder ?: continue
            render(holder, top, p)
        }
    }

    fun closeGuis() {
        for (p in Bukkit.getOnlinePlayers()) {
            if (p.openInventory.topInventory.holder is VoteHolder) p.closeInventory()
        }
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val holder = e.inventory.holder as? VoteHolder ?: return
        e.isCancelled = true
        val p = e.whoClicked as? Player ?: return
        if (e.clickedInventory != e.inventory) return
        val id = holder.slots[e.slot] ?: return
        vote(p, id)
    }

    @EventHandler
    fun onDrag(e: InventoryDragEvent) {
        if (e.inventory.holder is VoteHolder) e.isCancelled = true
    }

    // ------------------------------------------------------------------
    // příprava / uvolnění světa
    // ------------------------------------------------------------------

    /**
     * Připraví arénu. Legacy mapa se jen napojí na existující svět. Ostatní mapy se do dočasného světa
     * nahrají takto (funguje pro starý i nový layout světů Paperu 26.1+, kde jsou světy v
     * <level>/dimensions/minecraft/<jméno>/):
     *   1) Paper vytvoří prázdný svět (složka + metadata se vytvoří správně pro danou verzi),
     *   2) svět se uvolní, 3) asynchronně se do jeho složky nakopírují region/, entities/ a poi/ šablony,
     *   4) svět se načte znovu.
     * [callback] běží na hlavním vlákně.
     */
    fun prepare(def: MapDefinition, callback: (Arena?) -> Unit) {
        val source = def.source
        if (def.folder == null || source == null) {
            val w = Bukkit.getWorld(config.world) ?: Bukkit.getWorlds().firstOrNull()
            callback(w?.let { Arena(def, it, false) })
            return
        }

        val name = "$ARENA_PREFIX${def.id.lowercase().replace(Regex("[^a-z0-9_-]"), "_")}_${counter.incrementAndGet()}"
        plugin.log.info("Připravuji mapu '${def.id}' ve světě '$name'...")

        val empty = createWorld(name, def) ?: return callback(null)
        val dir = findWorldDir(name)
        if (dir == null) {
            plugin.log.severe("Nenašel jsem složku světa '$name' (layout světů). Zkontroluj verzi serveru.")
            Bukkit.unloadWorld(empty, false)
            return callback(null)
        }
        if (!Bukkit.unloadWorld(empty, true)) {
            plugin.log.severe("Prázdný svět '$name' se nepodařilo uvolnit.")
            return callback(null)
        }

        plugin.server.scheduler.runTaskAsynchronously(plugin, Runnable {
            val copied = try {
                for (sub in DATA_DIRS) {
                    File(dir, sub).deleteRecursively()
                    val from = File(source, sub)
                    if (from.isDirectory) from.copyRecursively(File(dir, sub), overwrite = true)
                }
                true
            } catch (e: Exception) {
                plugin.log.severe("Kopírování mapy '${def.id}' selhalo: ${e.message}")
                false
            }
            plugin.server.scheduler.runTask(plugin, Runnable {
                if (!copied) {
                    deleteArenaDir(dir, name)
                    return@Runnable callback(null)
                }
                val world = createWorld(name, def)
                if (world == null) {
                    deleteArenaDir(dir, name)
                    return@Runnable callback(null)
                }
                world.isAutoSave = false // dočasný svět se nikdy neukládá
                world.setStorm(false)
                if (def.time >= 0) world.time = def.time
                plugin.log.info("Mapa '${def.id}' je připravená.")
                callback(Arena(def, world, true))
            })
        })
    }

    private fun createWorld(name: String, def: MapDefinition): World? = try {
        val creator = WorldCreator(name)
        if (def.voidWorld) creator.generator(VoidChunkGenerator())
        creator.createWorld()
    } catch (e: Exception) {
        plugin.log.severe("Vytvoření světa '$name' selhalo: ${e.message}")
        null
    }

    // ---------- layout světů ----------

    /** Kořen levelu (hlavního světa). Od Paperu 26.1 v něm leží dimensions/<namespace>/<klíč>/. */
    private fun levelRoot(): File {
        val folder = Bukkit.getWorlds().first().worldFolder.absoluteFile
        // kdyby API vracelo složku dimenze (.../dimensions/minecraft/overworld), vyjdeme nad "dimensions"
        var cur: File? = folder
        repeat(4) {
            if (cur?.name == "dimensions") cur?.parentFile?.let { return it }
            cur = cur?.parentFile
        }
        return folder
    }

    private fun searchDirs(): List<File> = listOf(
        File(levelRoot(), "dimensions/minecraft"), // Paper 26.1+
        Bukkit.getWorldContainer().absoluteFile,   // starší verze
    )

    /** Složka dočasného světa podle jména (nikdy nepoužíváme World#getWorldFolder – v 26.1+ je to kořen levelu!). */
    private fun findWorldDir(name: String): File? =
        searchDirs().map { File(it, name) }.firstOrNull { it.isDirectory }

    /** Smaže složku jen když je to opravdu dočasný svět pluginu. */
    private fun deleteArenaDir(dir: File, name: String) {
        if (!name.startsWith(ARENA_PREFIX) || dir.name != name) {
            plugin.log.warn("Odmítám smazat '${dir.path}' – nevypadá jako dočasný svět pluginu.")
            return
        }
        dir.deleteRecursively()
    }

    /** Vyvede hráče z dočasného světa, svět uvolní a smaže jeho složku. */
    fun release(arena: Arena, sync: Boolean = false) {
        if (!arena.temporary) return
        val world = arena.world
        val name = world.name
        val dir = findWorldDir(name)
        val fallback = gm.lobbyLocation() ?: Bukkit.getWorlds().firstOrNull { it != world }?.spawnLocation
        for (p in world.players.toList()) fallback?.let { p.teleport(it) }

        if (!Bukkit.unloadWorld(world, false)) {
            plugin.log.warn("Svět '$name' se nepodařilo uvolnit, smaže se při dalším startu.")
            return
        }
        if (dir == null) return
        if (sync) deleteArenaDir(dir, name)
        else plugin.server.scheduler.runTaskAsynchronously(plugin, Runnable { deleteArenaDir(dir, name) })
    }

    /** Zbytky po pádu serveru (neuvolněné dočasné světy). */
    fun cleanupLeftovers() {
        for (root in searchDirs()) {
            root.listFiles { f -> f.isDirectory && f.name.startsWith(ARENA_PREFIX) }
                ?.filter { Bukkit.getWorld(it.name) == null }
                ?.forEach {
                    plugin.log.info("Mažu zbytek dočasné mapy '${it.name}'.")
                    deleteArenaDir(it, it.name)
                }
        }
    }
}
