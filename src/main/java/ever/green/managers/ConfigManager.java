package ever.green.managers;

import ever.green.Graves;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;

public class ConfigManager {
    private final Graves plugin;
    private FileConfiguration config;

    public ConfigManager(Graves plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        plugin.reloadConfig();
        this.config = plugin.getConfig();
    }

    public Component getMessage(String path) {
        return ColorUtil.parse(getPrefixedString(path));
    }

    public Component getRaw(String path) {
        return ColorUtil.parse(getRawString(path));
    }

    public String getRawString(String path) {
        return config.getString("messages." + path, "");
    }

    public String getPrefixedString(String path) {
        String prefix = config.getString("messages.prefix", "");
        return prefix + config.getString("messages." + path, "");
    }

    public List<String> getHologramLines() { return config.getStringList("hologram"); }
    public int getExpirationHours() { return config.getInt("settings.expiration-hours", 24); }
    public String getDatabaseFile() { return config.getString("settings.database-file", "graves.db"); }
    public boolean isHologramSeeThrough() { return config.getBoolean("visuals.hologram-see-through", true); }

    public Particle getSpawnParticle() { return Particle.valueOf(config.getString("particles.spawn-particle", "SOUL_FIRE_FLAME")); }
    public Particle getAmbientParticle() { return Particle.valueOf(config.getString("particles.ambient-particle", "TOWN_AURA")); }
    public Particle getLootParticle() { return Particle.valueOf(config.getString("particles.loot-particle", "SCULK_SOUL")); }

    public Sound getSpawnSound() { return Sound.valueOf(config.getString("sounds.spawn-sound", "BLOCK_RESPAWN_ANCHOR_SET_SPAWN")); }
    public Sound getLootSound() { return Sound.valueOf(config.getString("sounds.loot-sound", "ENTITY_PLAYER_LEVELUP")); }
    public Sound getBreakSound() { return Sound.valueOf(config.getString("sounds.break-sound", "BLOCK_DEEPSLATE_BREAK")); }
    public Sound getExpireSound() { return Sound.valueOf(config.getString("sounds.expire-sound", "BLOCK_GRAVEL_BREAK")); }
}