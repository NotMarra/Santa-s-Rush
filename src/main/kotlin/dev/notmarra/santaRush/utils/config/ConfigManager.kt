package dev.notmarra.santaRush.utils.config

import dev.notmarra.santaRush.SantaRush
import org.spongepowered.configurate.kotlin.objectMapperFactory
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
            .defaultOptions { options ->
                options.serializers { it.registerAnnotatedObjects(objectMapperFactory()) }
            }
            .build()

        try {
            val root = loader.load()
            config = root.get(MainConfig::class.java) ?: MainConfig()
        } catch (e: Exception) {
            plugin.log.severe("Nepodařilo se načíst config.yml, používám výchozí hodnoty: ${e.message}")
            config = MainConfig()
        }
    }
}
