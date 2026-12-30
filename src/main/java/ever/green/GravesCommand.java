package ever.green;

import ever.green.managers.ConfigManager;
import ever.green.managers.GraveManager;
import ever.green.managers.GraveManager.Grave;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class GravesCommand implements CommandExecutor {
    private static final long SHARE_COOLDOWN_MS = 10_000L;

    private final GraveManager graveManager;
    private final ConfigManager configManager;
    private final Map<UUID, Long> shareCooldowns = new ConcurrentHashMap<>();

    public GravesCommand(GraveManager graveManager, ConfigManager configManager) {
        this.graveManager = graveManager;
        this.configManager = configManager;
    }

    private boolean hasTpPermission(Player player) {
        return player.hasPermission("evergreen.graves.tp") || player.hasPermission("graves.tp");
    }

    private Location findSafeTeleportLocation(Location graveLoc) {
        org.bukkit.World world = graveLoc.getWorld();
        if (world == null) return graveLoc.clone().add(0.5, 1.0, 0.5);

        int bx = graveLoc.getBlockX();
        int by = graveLoc.getBlockY();
        int bz = graveLoc.getBlockZ();

        // Preferred: standing directly above the grave head (feet at y+1, head at y+2)
        if (isPassable(world, bx, by + 1, bz) && isPassable(world, bx, by + 2, bz)) {
            return new Location(world, bx + 0.5, by + 1.0, bz + 0.5, graveLoc.getYaw(), graveLoc.getPitch());
        }
        // Fallback for 2-high tunnels: stand on the grave block itself (feet at y, head at y+1)
        if (isPassable(world, bx, by + 1, bz)) {
            return new Location(world, bx + 0.5, by, bz + 0.5, graveLoc.getYaw(), graveLoc.getPitch());
        }
        // Search adjacent blocks within 2 blocks for 2-block headroom
        for (int r = 1; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        int tx = bx + dx;
                        int ty = by + dy;
                        int tz = bz + dz;
                        if (ty < world.getMinHeight() + 1 || ty + 1 >= world.getMaxHeight()) continue;
                        if (world.getBlockAt(tx, ty - 1, tz).getType().isSolid()
                                && isPassable(world, tx, ty, tz)
                                && isPassable(world, tx, ty + 1, tz)) {
                            return new Location(world, tx + 0.5, ty, tz + 0.5, graveLoc.getYaw(), graveLoc.getPitch());
                        }
                    }
                }
            }
        }
        return new Location(world, bx + 0.5, by, bz + 0.5, graveLoc.getYaw(), graveLoc.getPitch());
    }

    private boolean isPassable(org.bukkit.World world, int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) return false;
        org.bukkit.Material type = world.getBlockAt(x, y, z).getType();
        return !type.isSolid() && type != org.bukkit.Material.LAVA;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) return true;

        if (args.length >= 2 && args[0].equalsIgnoreCase("share")) {
            Grave grave = graveManager.getGraveById(args[1]);
            if (grave != null && (grave.getOwnerUuid().equals(player.getUniqueId()) || player.hasPermission("evergreen.graves.loototherpeoplesgraves"))) {
                long now = System.currentTimeMillis();
                Long last = shareCooldowns.get(player.getUniqueId());
                if (last != null && (now - last) < SHARE_COOLDOWN_MS) {
                    long remainingSec = Math.max(1L, (SHARE_COOLDOWN_MS - (now - last) + 999L) / 1000L);
                    player.sendMessage(ColorUtil.parse(configManager.getRawString("prefix") + "&#ff5555Please wait " + remainingSec + "s before sharing grave coordinates again."));
                    return true;
                }
                shareCooldowns.put(player.getUniqueId(), now);

                Location loc = grave.getLocation();

                String msg = configManager.getRawString("shared-format")
                        .replace("%player%", grave.getOwnerName())
                        .replace("%x%", String.valueOf(loc.getBlockX()))
                        .replace("%y%", String.valueOf(loc.getBlockY()))
                        .replace("%z%", String.valueOf(loc.getBlockZ()))
                        .replace("%world%", loc.getWorld().getName());
                Component base = ColorUtil.parse(msg);
                String coordsStr = loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ();
                String tpposCmd = "/tppos " + coordsStr + " " + loc.getWorld().getName();
                Component staffClickable = base
                        .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto autofill &#48ab76" + tpposCmd)))
                        .clickEvent(ClickEvent.suggestCommand(tpposCmd));
                Component playerClickable = base
                        .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto copy &#48ab76" + coordsStr)))
                        .clickEvent(ClickEvent.copyToClipboard(coordsStr));
                for (Player online : Bukkit.getOnlinePlayers()) {
                    online.sendMessage(online.hasPermission("essentials.tppos") ? staffClickable : playerClickable);
                }
                Bukkit.getConsoleSender().sendMessage(base);
            }
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("tp")) {
            if (!hasTpPermission(player)) {
                player.sendMessage(configManager.getMessage("no-permission"));
                return true;
            }
            Grave grave = graveManager.getGraveById(args[1]);
            if (grave != null) {
                boolean isOwner = grave.getOwnerUuid().equals(player.getUniqueId());
                boolean isStaff = player.hasPermission("evergreen.graves.others") || player.hasPermission("evergreen.graves.loototherpeoplesgraves");
                if (!isOwner && !isStaff) {
                    player.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                player.teleportAsync(findSafeTeleportLocation(grave.getLocation()));
                player.sendMessage(configManager.getMessage("tp-success"));
            }
            return true;
        }

        if (args.length >= 1 && args[0].equalsIgnoreCase("compass")) {
            List<Grave> list = graveManager.getGravesByPlayer(player.getUniqueId());
            if (list.isEmpty()) {
                player.sendMessage(configManager.getMessage("no-graves"));
                return true;
            }

            NamespacedKey isCompassKey = new NamespacedKey(graveManager.getPlugin(), "is_compass");
            for (ItemStack item : player.getInventory().getContents()) {
                if (item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE)) {
                    player.sendMessage(ColorUtil.parse(configManager.getPrefixedString("already-have-compass")));
                    return true;
                }
            }

            ItemStack compass = graveManager.createRecoveryCompass(list.get(0));
            player.getInventory().addItem(compass);
            player.sendMessage(ColorUtil.parse(configManager.getPrefixedString("compass-received")));
            return true;
        }

        // --- NEW: /graves <player> logic for staff ---
        if (args.length == 1 && !args[0].equalsIgnoreCase("compass")) {
            if (!player.hasPermission("evergreen.graves.others")) {
                player.sendMessage(configManager.getMessage("no-permission"));
                return true;
            }

            OfflinePlayer target = Bukkit.getOfflinePlayer(args[0]);
            if (target == null || (!target.hasPlayedBefore() && !target.isOnline())) {
                player.sendMessage(ColorUtil.parse(configManager.getRawString("prefix") + "&#7db597Player not found."));
                return true;
            }

            List<Grave> list = graveManager.getGravesByPlayer(target.getUniqueId());
            if (list.isEmpty()) {
                player.sendMessage(ColorUtil.parse(configManager.getRawString("prefix") + "&#7db597That player has no active graves."));
                return true;
            }

            player.sendMessage(ColorUtil.parse("&#48ab76--- &#7db597" + target.getName() + "'s Active Graves &#48ab76---"));
            for (Grave g : list) {
                Location l = g.getLocation();
                String coordsStr = l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ();
                String listLine = "&#7db597• &#48ab76" + l.getWorld().getName() + " &#7db597(" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ() + ")";
                Component line = ColorUtil.parse(listLine)
                        .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto copy &#48ab76" + coordsStr)))
                        .clickEvent(ClickEvent.copyToClipboard(coordsStr))
                        .append(ColorUtil.parse(" &#48ab76[TP]").hoverEvent(HoverEvent.showText(Component.text("Teleport to this grave"))).clickEvent(ClickEvent.runCommand("/graves tp " + g.getId())));
                player.sendMessage(line);
            }
            return true;
        }

        // Default: /graves for self
        List<Grave> list = graveManager.getGravesByPlayer(player.getUniqueId());
        if (list.isEmpty()) {
            player.sendMessage(configManager.getMessage("no-graves"));
            return true;
        }

        player.sendMessage(configManager.getRaw("graves-header"));
        for (Grave g : list) {
            Location l = g.getLocation();
            String coordsStr = l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ();

            String listLine = "&#7db597• &#48ab76" + l.getWorld().getName() + " &#7db597(" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ() + ")";
            Component coordsComp = ColorUtil.parse(listLine);
            if (player.hasPermission("essentials.tppos")) {
                String tpposCmd = "/tppos " + coordsStr + " " + l.getWorld().getName();
                coordsComp = coordsComp
                        .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto autofill &#48ab76" + tpposCmd)))
                        .clickEvent(ClickEvent.suggestCommand(tpposCmd));
            } else {
                coordsComp = coordsComp
                        .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto copy &#48ab76" + coordsStr)))
                        .clickEvent(ClickEvent.copyToClipboard(coordsStr));
            }
            Component line = coordsComp
                    .append(ColorUtil.parse(" &#7db597[COPY]").hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto copy &#48ab76" + coordsStr))).clickEvent(ClickEvent.copyToClipboard(coordsStr)))
                    .append(ColorUtil.parse(" &#48ab76[SHARE]").hoverEvent(HoverEvent.showText(Component.text("Share to chat"))).clickEvent(ClickEvent.runCommand("/graves share " + g.getId())));

            if (hasTpPermission(player)) {
                line = line.append(ColorUtil.parse(" &#48ab76[TP]").hoverEvent(HoverEvent.showText(Component.text("Teleport to this grave"))).clickEvent(ClickEvent.runCommand("/graves tp " + g.getId())));
            }
            player.sendMessage(line);
        }
        return true;
    }
}