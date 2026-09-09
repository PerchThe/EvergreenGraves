package ever.green.utils;

import ever.green.Graves;
import ever.green.managers.GraveManager.Grave;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import java.util.List;

public class PAPIExpansion extends PlaceholderExpansion {
    private final Graves plugin;

    public PAPIExpansion(Graves plugin) { this.plugin = plugin; }

    @Override public @NotNull String getIdentifier() { return "evergreengraves"; }
    @Override public @NotNull String getAuthor() { return "KayaLambrechts"; }
    @Override public @NotNull String getVersion() { return "26.8.1"; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) return "";
        List<Grave> graves = plugin.getGraveManager().getGravesByPlayer(player.getUniqueId());
        if (graves.isEmpty()) return "N/A";

        Grave lastGrave = graves.get(0);
        return switch (params.toLowerCase()) {
            case "last_x" -> String.valueOf(lastGrave.getLocation().getBlockX());
            case "last_y" -> String.valueOf(lastGrave.getLocation().getBlockY());
            case "last_z" -> String.valueOf(lastGrave.getLocation().getBlockZ());
            case "last_world" -> lastGrave.getLocation().getWorld().getName();
            case "count" -> String.valueOf(graves.size());
            default -> null;
        };
    }
}