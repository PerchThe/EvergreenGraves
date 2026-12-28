package ever.green.managers;

import ever.green.Graves;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;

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

    public Particle getSpawnParticle() {
        return resolveParticle(config.getString("particles.spawn-particle", "SOUL_FIRE_FLAME"), "SOUL_FIRE_FLAME", "FLAME");
    }

    public Particle getAmbientParticle() {
        return resolveParticle(config.getString("particles.ambient-particle", "MYCELIUM"), "MYCELIUM", "TOWN_AURA", "SOUL");
    }

    public Particle getLootParticle() {
        return resolveParticle(config.getString("particles.loot-particle", "SCULK_SOUL"), "SCULK_SOUL", "SOUL");
    }

    public Sound getSpawnSound() {
        return resolveSound(config.getString("sounds.spawn-sound", "BLOCK_RESPAWN_ANCHOR_SET_SPAWN"), Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN);
    }

    public Sound getLootSound() {
        return resolveSound(config.getString("sounds.loot-sound", "ENTITY_PLAYER_LEVELUP"), Sound.ENTITY_PLAYER_LEVELUP);
    }

    public Sound getBreakSound() {
        return resolveSound(config.getString("sounds.break-sound", "BLOCK_DEEPSLATE_BREAK"), Sound.BLOCK_DEEPSLATE_BREAK);
    }

    public Sound getExpireSound() {
        return resolveSound(config.getString("sounds.expire-sound", "BLOCK_GRAVEL_BREAK"), Sound.BLOCK_GRAVEL_BREAK);
    }

    private Particle resolveParticle(String configured, String... fallbacks) {
        if (configured != null && !configured.isBlank()) {
            String normalized = configured.trim().toUpperCase(Locale.ROOT);
            if ("TOWN_AURA".equals(normalized)) {
                Particle p = tryParticle("MYCELIUM");
                if (p != null) return p;
            }
            Particle p = tryParticle(normalized);
            if (p != null) return p;
        }
        for (String fb : fallbacks) {
            Particle p = tryParticle(fb);
            if (p != null) return p;
        }
        return Particle.FLAME;
    }

    private static Particle tryParticle(String name) {
        try {
            return Particle.valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Sound resolveSound(String configured, Sound fallback) {
        if (configured == null || configured.isBlank()) return fallback;
        String trimmed = configured.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        NamespacedKey exactKey = NamespacedKey.fromString(lower.contains(":") ? lower : "minecraft:" + lower);
        if (exactKey != null) {
            Sound s = Registry.SOUNDS.get(exactKey);
            if (s != null) return s;
        }

        String dotted = lower.replace('_', '.');
        NamespacedKey dottedKey = NamespacedKey.fromString(dotted.contains(":") ? dotted : "minecraft:" + dotted);
        if (dottedKey != null) {
            Sound s = Registry.SOUNDS.get(dottedKey);
            if (s != null) return s;
        }

        for (Sound candidate : Registry.SOUNDS) {
            if (candidate.getKey().getKey().replace('.', '_').equalsIgnoreCase(trimmed)) {
                return candidate;
            }
        }
        return fallback;
    }
}