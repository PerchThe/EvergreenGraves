package ever.green;

import ever.green.listeners.GraveListener;
import ever.green.managers.ConfigManager;
import ever.green.managers.DatabaseManager;
import ever.green.managers.GraveManager;
import ever.green.utils.PAPIExpansion;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public class Graves extends JavaPlugin {

    private ConfigManager configManager;
    private DatabaseManager databaseManager;
    private GraveManager graveManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.configManager = new ConfigManager(this);
        this.databaseManager = new DatabaseManager(this);
        databaseManager.connect();
        databaseManager.createTables();

        this.graveManager = new GraveManager(this, databaseManager, configManager);
        graveManager.loadActiveGraves();

        getServer().getPluginManager().registerEvents(new GraveListener(graveManager, configManager), this);
        Objects.requireNonNull(getCommand("graves")).setExecutor(new GravesCommand(graveManager, configManager));

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new PAPIExpansion(this).register();
        }

        getLogger().info("Evergreen Graves plugin successfully enabled!");
    }

    @Override
    public void onDisable() {
        if (graveManager != null) graveManager.despawnAllVisuals();
        if (databaseManager != null) databaseManager.disconnect();
        getLogger().info("Evergreen Graves plugin disabled.");
    }

    public ConfigManager getConfigManager() { return configManager; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public GraveManager getGraveManager() { return graveManager; }
}