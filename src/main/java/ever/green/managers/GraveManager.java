package ever.green.managers;

import ever.green.Graves;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class GraveManager {

    public static final NamespacedKey EDITOR_ACTIVE_KEY = new NamespacedKey("evergreen", "editor_active");

    private final Graves plugin;
    private final DatabaseManager databaseManager;
    private final ConfigManager configManager;
    private final Map<String, Grave> activeGraves = new ConcurrentHashMap<>();
    private final Map<UUID, String> interactionToGraveId = new ConcurrentHashMap<>();
    private final Map<String, String> blockToGraveId = new ConcurrentHashMap<>();

    private static String blockKey(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        return loc.getWorld().getName() + ":" + loc.getBlockX() + ":" + loc.getBlockY() + ":" + loc.getBlockZ();
    }

    private final NamespacedKey graveEntityKey;
    private final NamespacedKey graveIdKey;

    public GraveManager(Graves plugin, DatabaseManager databaseManager, ConfigManager configManager) {
        this.plugin = plugin;
        this.databaseManager = databaseManager;
        this.configManager = configManager;
        this.graveEntityKey = new NamespacedKey(plugin, "grave_entity");
        this.graveIdKey = new NamespacedKey(plugin, "grave_id");
        startHologramTicker();
        startCompassTicker();
    }

    public Graves getPlugin() { return plugin; }

    public boolean isPlayerInExternalEditor(Player player) {
        if (player == null) return false;
        if (player.getPersistentDataContainer().has(EDITOR_ACTIVE_KEY, PersistentDataType.STRING)) {
            return true;
        }
        return player.hasMetadata("evergreen_editor_active");
    }

    public void loadActiveGraves() {
        for (Grave grave : databaseManager.loadAllGraves()) {
            if (grave.isExpired()) {
                dropGraveContents(grave);
                databaseManager.deleteGrave(grave.getId());
            } else {
                activeGraves.put(grave.getId(), grave);
                spawnVisuals(grave);
            }
        }
    }

    public Location findSafeLocation(Location start) {
        return findSafeLocation(start, null);
    }

    public Location findSafeLocation(Location start, Player player) {
        org.bukkit.World world = start.getWorld();
        WorldBorder border = world.getWorldBorder();

        int startX = start.getBlockX();
        int startY = start.getBlockY();
        int startZ = start.getBlockZ();

        Location center = border.getCenter();
        double halfSize = (border.getSize() / 2.0) - 2.0;
        if (halfSize > 0) {
            double minX = center.getX() - halfSize;
            double maxX = center.getX() + halfSize;
            double minZ = center.getZ() - halfSize;
            double maxZ = center.getZ() + halfSize;

            startX = (int) Math.floor(Math.max(minX, Math.min(maxX, startX)));
            startZ = (int) Math.floor(Math.max(minZ, Math.min(maxZ, startZ)));
        }

        // Pass 1: Same room / floor nearby (r <= 8, |dy| <= 4), strongly preferring same Y-level
        Location localSafe = searchBestInArea(world, border, start, player, startX, startY, startZ, 8, 4, 3);
        if (localSafe != null) {
            return localSafe;
        }

        // Pass 2: Wider horizontal search on roughly the same level (r <= 25, |dy| <= 8)
        // Prevents deaths near/inside untrusted claims from dropping 20-35 blocks into a cave below
        // when valid ground exists horizontally on the same floor.
        Location levelSafe = searchBestInArea(world, border, start, player, startX, startY, startZ, 25, 8, 4);
        if (levelSafe != null) {
            return levelSafe;
        }

        // Pass 3: Full vertical fallback (e.g. mid-air elytra death or cliff/void), closest true 3D distance
        return searchBestInArea(world, border, start, player, startX, startY, startZ, 25, 35, 1);
    }

    private Location searchBestInArea(org.bukkit.World world, WorldBorder border, Location start, Player player,
                                      int startX, int startY, int startZ, int maxRadius, int maxYOffset, int yWeight) {
        Location best = null;
        long bestScore = Long.MAX_VALUE;

        for (int dx = -maxRadius; dx <= maxRadius; dx++) {
            int checkX = startX + dx;
            for (int dz = -maxRadius; dz <= maxRadius; dz++) {
                int checkZ = startZ + dz;

                long horizSq = (long) dx * dx + (long) dz * dz;
                // Prune columns that cannot possibly beat our current best candidate
                if (horizSq * 4L > bestScore) continue;

                if (!world.isChunkLoaded(checkX >> 4, checkZ >> 4)) continue;

                for (int d = 0; d <= maxYOffset; d++) {
                    long weightedY = (long) d * yWeight;
                    long minPossibleScore = (horizSq + weightedY * weightedY) * 4L;
                    if (minPossibleScore > bestScore) break;

                    int[] offsets = (d == 0) ? new int[]{0} : new int[]{-d, d};
                    for (int yOffset : offsets) {
                        int y = startY + yOffset;
                        if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;

                        // Tie-breaker: prefer dy == 0 (0), then slightly below (1), then above (2)
                        long tieBreak = (yOffset == 0) ? 0L : (yOffset < 0 ? 1L : 2L);
                        long score = (horizSq + weightedY * weightedY) * 4L + tieBreak;
                        if (score >= bestScore) continue;

                        Location candidate = new Location(world, checkX + 0.5, y, checkZ + 0.5);
                        if (!border.isInside(candidate)) continue;

                        Location blockLoc = new Location(world, checkX, y, checkZ);
                        String bKey = blockKey(blockLoc);
                        if (bKey != null && blockToGraveId.containsKey(bKey)) continue;

                        Material floor = world.getBlockAt(checkX, y - 1, checkZ).getType();
                        Material space1 = world.getBlockAt(checkX, y, checkZ).getType();
                        Material space2 = world.getBlockAt(checkX, y + 1, checkZ).getType();

                        if (isSafeFloor(floor) && isSafeGravePlacement(space1) && isSafeSpace(space2) && canPlaceInClaim(player, blockLoc)) {
                            bestScore = score;
                            best = blockLoc;
                        }
                    }
                }
            }
        }

        if (best != null) {
            best.setYaw(start.getYaw());
            best.setPitch(start.getPitch());
        }
        return best;
    }

    private boolean isSafeFloor(Material type) {
        return type.isSolid() && type != Material.MAGMA_BLOCK && type != Material.CACTUS && type != Material.CAMPFIRE && type != Material.SOUL_CAMPFIRE;
    }

    private boolean isSafeGravePlacement(Material type) {
        if (type.isAir()) return true;
        String name = type.name();
        return name.equals("SHORT_GRASS")
                || name.equals("GRASS")
                || name.equals("TALL_GRASS")
                || name.equals("FERN")
                || name.equals("LARGE_FERN")
                || name.equals("DEAD_BUSH")
                || name.equals("SNOW")
                || name.equals("GLOW_LICHEN")
                || name.equals("SCULK_VEIN");
    }

    private boolean isSafeSpace(Material type) {
        return !type.isSolid() && type != Material.LAVA && type != Material.WATER && type != Material.FIRE && type != Material.SOUL_FIRE;
    }

    private boolean canPlaceInClaim(Player player, Location loc) {
        if (player == null || loc == null) return true;
        if (Bukkit.getPluginManager().getPlugin("GriefPrevention") == null) return true;
        try {
            Class<?> gpClass = Class.forName("me.ryanhamshire.GriefPrevention.GriefPrevention");
            Field instanceField = gpClass.getField("instance");
            Object gp = instanceField.get(null);
            if (gp == null) return true;
            Field dataStoreField = gpClass.getField("dataStore");
            Object dataStore = dataStoreField.get(gp);
            if (dataStore == null) return true;

            Class<?> claimClass = Class.forName("me.ryanhamshire.GriefPrevention.Claim");
            Method getClaimAt = dataStore.getClass().getMethod("getClaimAt", Location.class, boolean.class, claimClass);
            Object claim = getClaimAt.invoke(dataStore, loc, false, null);
            if (claim == null) return true;

            Method allowBuild = claimClass.getMethod("allowBuild", Player.class, Material.class);
            Object denial = allowBuild.invoke(claim, player, Material.PLAYER_HEAD);
            return denial == null;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private org.bukkit.block.BlockFace yawToFace(float yaw) {
        String[] faces = {"SOUTH", "SOUTH_SOUTH_WEST", "SOUTH_WEST", "WEST_SOUTH_WEST", "WEST", "WEST_NORTH_WEST", "NORTH_WEST", "NORTH_NORTH_WEST", "NORTH", "NORTH_NORTH_EAST", "NORTH_EAST", "EAST_NORTH_EAST", "EAST", "EAST_SOUTH_EAST", "SOUTH_EAST", "SOUTH_SOUTH_EAST"};
        int index = Math.round(yaw / 22.5f) & 15;
        return org.bukkit.block.BlockFace.valueOf(faces[index]);
    }

    public Grave createGrave(Player player, Location safeLoc, ItemStack[] contents, int exp) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        Grave grave = new Grave(id, player.getUniqueId(), player.getName(), safeLoc, System.currentTimeMillis(), System.currentTimeMillis() + (configManager.getExpirationHours() * 3600000L), contents, exp);
        activeGraves.put(id, grave);
        databaseManager.saveGrave(grave);
        spawnVisuals(grave);
        return grave;
    }

    public ItemStack createRecoveryCompass(Grave grave) {
        ItemStack compass = new ItemStack(Material.COMPASS);
        CompassMeta meta = (CompassMeta) compass.getItemMeta();

        if (meta != null) {
            Location centerLoc = grave.getLocation().clone().add(0.5, 0.5, 0.5);
            meta.setLodestone(centerLoc);
            meta.setLodestoneTracked(false);
            meta.displayName(ColorUtil.parse(configManager.getRawString("compass-name")));

            List<Component> lore = new ArrayList<>();
            lore.add(ColorUtil.parse("&#7db597Points to your grave at:"));
            lore.add(ColorUtil.parse("&#48ab76" + centerLoc.getBlockX() + ", " + centerLoc.getBlockY() + ", " + centerLoc.getBlockZ()));
            lore.add(ColorUtil.parse("&#7db597Dimension: &#48ab76" + centerLoc.getWorld().getName()));
            meta.lore(lore);

            NamespacedKey isCompassKey = new NamespacedKey(plugin, "is_compass");
            NamespacedKey expiryKey = new NamespacedKey(plugin, "compass_expiry");

            meta.getPersistentDataContainer().set(isCompassKey, PersistentDataType.BYTE, (byte) 1);
            meta.getPersistentDataContainer().set(expiryKey, PersistentDataType.LONG, System.currentTimeMillis() + 3600000L);

            compass.setItemMeta(meta);
        }
        return compass;
    }

    public void spawnVisuals(Grave grave) {
        Location loc = grave.getLocation();
        if (!loc.getChunk().isLoaded()) {
            loc.getChunk().load();
        }

        Location centerLoc = loc.clone().add(0.5, 0.5, 0.5);

        for (Entity nearby : loc.getWorld().getNearbyEntities(centerLoc, 2.5, 2.5, 2.5)) {
            if (nearby.getPersistentDataContainer().has(graveEntityKey, PersistentDataType.BYTE)) {
                String nearbyGraveId = nearby.getPersistentDataContainer().get(graveIdKey, PersistentDataType.STRING);
                if (nearbyGraveId == null || grave.getId().equals(nearbyGraveId) || !activeGraves.containsKey(nearbyGraveId)) {
                    nearby.remove();
                }
            }
        }

        Block block = loc.getBlock();
        block.setType(Material.AIR, false);
        block.setType(Material.PLAYER_HEAD, false);

        org.bukkit.block.BlockState state = block.getState();
        if (state instanceof org.bukkit.block.Skull skull) {
            Player onlineOwner = Bukkit.getPlayer(grave.getOwnerUuid());
            if (onlineOwner != null) {
                skull.setPlayerProfile(onlineOwner.getPlayerProfile());
            } else {
                skull.setOwningPlayer(Bukkit.getOfflinePlayer(grave.getOwnerUuid()));
            }
            org.bukkit.block.data.Rotatable rotatable = (org.bukkit.block.data.Rotatable) skull.getBlockData();
            rotatable.setRotation(yawToFace(loc.getYaw()));
            skull.setBlockData(rotatable);
            skull.update(true, false);
        }
        String placedKey = blockKey(block.getLocation());
        if (placedKey != null) blockToGraveId.put(placedKey, grave.getId());

        List<UUID> stands = new ArrayList<>();
        List<String> lines = configManager.getHologramLines();
        Location textLoc = loc.clone().add(0.5, 0.8 + (lines.size() * 0.25), 0.5);

        long remaining = grave.getExpiresAt() - System.currentTimeMillis();
        long hours = TimeUnit.MILLISECONDS.toHours(remaining);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60;
        String timeStr = hours > 0 ? hours + "h " + minutes + "m" : minutes + "m";

        for (String line : lines) {
            if (line.trim().isEmpty()) {
                textLoc.subtract(0, 0.25, 0);
                continue;
            }
            ArmorStand stand = (ArmorStand) textLoc.getWorld().spawnEntity(textLoc, EntityType.ARMOR_STAND);
            stand.setInvisible(true);
            stand.setMarker(true);
            stand.setCustomNameVisible(true);
            stand.getPersistentDataContainer().set(graveEntityKey, PersistentDataType.BYTE, (byte) 1);
            stand.getPersistentDataContainer().set(graveIdKey, PersistentDataType.STRING, grave.getId());

            String parsedLine = line.replace("%owner%", grave.getOwnerName()).replace("%time_left%", timeStr);
            stand.customName(ColorUtil.parse(parsedLine));

            stands.add(stand.getUniqueId());
            textLoc.subtract(0, 0.25, 0);
        }
        grave.setArmorStandUuids(stands);

        Interaction interaction = (Interaction) loc.getWorld().spawnEntity(centerLoc, EntityType.INTERACTION);
        interaction.setInteractionWidth(2.0f);
        interaction.setInteractionHeight(2.0f);
        interaction.setResponsive(true);
        interaction.getPersistentDataContainer().set(graveEntityKey, PersistentDataType.BYTE, (byte) 1);
        interaction.getPersistentDataContainer().set(graveIdKey, PersistentDataType.STRING, grave.getId());

        grave.setInteractionEntityUuid(interaction.getUniqueId());
        interactionToGraveId.put(interaction.getUniqueId(), grave.getId());

        loc.getWorld().playSound(centerLoc, configManager.getSpawnSound(), 1.0f, 0.5f);
        loc.getWorld().spawnParticle(configManager.getSpawnParticle(), centerLoc, 50, 0.5, 0.5, 0.5, 0.05);
    }

    public void claimGrave(Player player, Grave grave) {
        if (player == null || grave == null) return;
        if (!activeGraves.containsKey(grave.getId())) return;
        if (isPlayerInExternalEditor(player)) {
            player.sendMessage(ColorUtil.parse("&#ff5555You cannot claim a grave while in an editor mode. Exit your editor first!"));
            return;
        }

        ItemStack[] contents = grave.getContents();
        boolean hasLeftovers = false;
        int invSize = player.getInventory().getSize();

        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType().isAir()) continue;
            if (i >= invSize) continue;

            ItemStack current = player.getInventory().getItem(i);
            if (current == null || current.getType().isAir()) {
                player.getInventory().setItem(i, item);
                contents[i] = null;
            }
        }

        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType().isAir()) continue;

            Map<Integer, ItemStack> failed = player.getInventory().addItem(item);
            if (failed.isEmpty()) {
                contents[i] = null;
            } else {
                contents[i] = failed.values().iterator().next();
                hasLeftovers = true;
            }
        }

        Location dropLoc = grave.getLocation().clone().add(0.5, 0.5, 0.5);

        if (!hasLeftovers) {
            NamespacedKey isCompassKey = new NamespacedKey(plugin, "is_compass");
            for (int i = 0; i < player.getInventory().getSize(); i++) {
                ItemStack invItem = player.getInventory().getItem(i);
                if (invItem != null && invItem.hasItemMeta() && invItem.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE)) {
                    player.getInventory().setItem(i, null);
                }
            }

            player.giveExp(grave.getExp());
            player.sendMessage(configManager.getMessage("grave-looted"));
            dropLoc.getWorld().playSound(dropLoc, configManager.getLootSound(), 0.8f, 1.2f);
            dropLoc.getWorld().playSound(dropLoc, configManager.getBreakSound(), 1.0f, 0.8f);
            dropLoc.getWorld().spawnParticle(configManager.getLootParticle(), dropLoc, 30, 0.3, 0.5, 0.3, 0.1);
            removeGrave(grave.getId());
        } else {
            grave.setContents(contents);
            databaseManager.saveGrave(grave);

            player.sendMessage(ColorUtil.parse(configManager.getPrefixedString("grave-partially-looted")));
            dropLoc.getWorld().playSound(dropLoc, configManager.getLootSound(), 0.8f, 1.2f);
        }
    }

    public void expireGrave(Grave grave) {
        if (grave == null) return;

        dropGraveContents(grave);

        Player owner = Bukkit.getPlayer(grave.getOwnerUuid());
        if (owner != null && owner.isOnline()) {
            Location centerLoc = grave.getLocation().clone().add(0.5, 0.5, 0.5);
            String msg = configManager.getPrefixedString("grave-expired")
                    .replace("%x%", String.valueOf(centerLoc.getBlockX()))
                    .replace("%y%", String.valueOf(centerLoc.getBlockY()))
                    .replace("%z%", String.valueOf(centerLoc.getBlockZ()));
            owner.sendMessage(ColorUtil.parse(msg));
        }

        removeGrave(grave.getId());
    }

    private void dropGraveContents(Grave grave) {
        Location loc = grave.getLocation();
        if (!loc.getChunk().isLoaded()) {
            loc.getChunk().load();
        }

        Location dropLoc = loc.clone().add(0.5, 0.5, 0.5);
        for (ItemStack item : grave.getContents()) {
            if (item != null && !item.getType().isAir()) {
                dropLoc.getWorld().dropItemNaturally(dropLoc, item);
            }
        }
    }

    public void removeGrave(String graveId) {
        Grave grave = activeGraves.remove(graveId);
        if (grave == null) return;

        Location loc = grave.getLocation().clone().add(0.5, 0.5, 0.5);
        loc.getWorld().playSound(loc, configManager.getExpireSound(), 1.0f, 0.5f);
        despawnVisuals(grave);
        databaseManager.deleteGrave(graveId);
    }

    public void despawnVisuals(Grave grave) {
        Location loc = grave.getLocation();
        if (!loc.getChunk().isLoaded()) {
            loc.getChunk().load();
        }

        Block block = loc.getBlock();
        if (block.getType() == Material.PLAYER_HEAD) {
            block.setType(Material.AIR);
        }
        String removedKey = blockKey(block.getLocation());
        if (removedKey != null) blockToGraveId.remove(removedKey);

        for (UUID uuid : grave.getArmorStandUuids()) {
            removeEntity(uuid);
        }

        if (grave.getInteractionEntityUuid() != null) {
            interactionToGraveId.remove(grave.getInteractionEntityUuid());
            removeEntity(grave.getInteractionEntityUuid());
        }

        Location centerLoc = loc.clone().add(0.5, 0.5, 0.5);
        for (Entity nearby : loc.getWorld().getNearbyEntities(centerLoc, 3.0, 3.0, 3.0)) {
            String gid = nearby.getPersistentDataContainer().get(graveIdKey, PersistentDataType.STRING);
            if (grave.getId().equals(gid)) {
                nearby.remove();
            }
        }
    }

    private void removeEntity(UUID uuid) {
        if (uuid == null) return;
        Entity entity = Bukkit.getEntity(uuid);
        if (entity != null && entity.isValid()) entity.remove();
    }

    public void despawnAllVisuals() { activeGraves.values().forEach(this::despawnVisuals); }

    private void startHologramTicker() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Grave grave : activeGraves.values()) {
                if (grave.isExpired()) {
                    Bukkit.getScheduler().runTask(plugin, () -> expireGrave(grave));
                    continue;
                }

                long remaining = grave.getExpiresAt() - System.currentTimeMillis();
                long hours = TimeUnit.MILLISECONDS.toHours(remaining);
                long minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60;
                String timeStr = hours > 0 ? hours + "h " + minutes + "m" : minutes + "m";

                List<String> lines = configManager.getHologramLines();
                int standIndex = 0;
                for (String line : lines) {
                    if (line.trim().isEmpty()) continue;
                    if (standIndex < grave.getArmorStandUuids().size()) {
                        UUID uuid = grave.getArmorStandUuids().get(standIndex);
                        Entity entity = Bukkit.getEntity(uuid);
                        if (entity instanceof ArmorStand stand) {
                            String parsed = line.replace("%owner%", grave.getOwnerName()).replace("%time_left%", timeStr);
                            stand.customName(ColorUtil.parse(parsed));
                        }
                    }
                    standIndex++;
                }

                Location center = grave.getLocation().clone().add(0.5, 0.5, 0.5);
                center.getWorld().spawnParticle(configManager.getAmbientParticle(), center, 2, 0.2, 0.2, 0.2, 0.01);
            }
        }, 100L, 100L);
    }

    private void startCompassTicker() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            NamespacedKey isCompassKey = new NamespacedKey(plugin, "is_compass");
            NamespacedKey expiryKey = new NamespacedKey(plugin, "compass_expiry");
            long now = System.currentTimeMillis();

            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean removed = false;
                for (int i = 0; i < player.getInventory().getSize(); i++) {
                    ItemStack item = player.getInventory().getItem(i);
                    if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) continue;

                    if (item.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE)) {
                        Long expiry = item.getItemMeta().getPersistentDataContainer().get(expiryKey, PersistentDataType.LONG);
                        if (expiry != null && now > expiry) {
                            player.getInventory().setItem(i, null);
                            removed = true;
                        }
                    }
                }
                if (removed) {
                    player.sendMessage(ColorUtil.parse(configManager.getPrefixedString("compass-expired")));
                }
            }
        }, 100L, 100L);
    }

    public Grave getByInteraction(UUID id) { String gid = interactionToGraveId.get(id); return gid != null ? activeGraves.get(gid) : null; }
    public Grave getByBlockLocation(Location loc) {
        String key = blockKey(loc);
        if (key == null) return null;
        String gid = blockToGraveId.get(key);
        return gid != null ? activeGraves.get(gid) : null;
    }
    public boolean isGraveEntity(Entity entity) {
        return entity != null && entity.getPersistentDataContainer().has(graveEntityKey, PersistentDataType.BYTE);
    }
    public Grave getGraveById(String id) { return activeGraves.get(id); }
    public List<Grave> getGravesByPlayer(UUID uuid) { return activeGraves.values().stream().filter(g -> g.getOwnerUuid().equals(uuid)).sorted(Comparator.comparingLong(Grave::getCreatedAt).reversed()).toList(); }

    public static class Grave {
        private final String id;
        private final UUID ownerUuid;
        private final String ownerName;
        private final Location location;
        private final long createdAt;
        private final long expiresAt;
        private ItemStack[] contents;
        private int exp;

        private UUID interactionEntityUuid;
        private List<UUID> armorStandUuids = new ArrayList<>();

        public Grave(String id, UUID ownerUuid, String ownerName, Location location, long createdAt, long expiresAt, ItemStack[] contents, int exp) {
            this.id = id; this.ownerUuid = ownerUuid; this.ownerName = ownerName;
            this.location = location; this.createdAt = createdAt; this.expiresAt = expiresAt;
            this.contents = contents; this.exp = exp;
        }

        public String getId() { return id; }
        public UUID getOwnerUuid() { return ownerUuid; }
        public String getOwnerName() { return ownerName; }
        public Location getLocation() { return location; }
        public long getCreatedAt() { return createdAt; }
        public long getExpiresAt() { return expiresAt; }
        public ItemStack[] getContents() { return contents; }
        public void setContents(ItemStack[] contents) { this.contents = contents; }
        public int getExp() { return exp; }
        public void setExp(int exp) { this.exp = exp; }
        public boolean isExpired() { return System.currentTimeMillis() >= expiresAt; }

        public UUID getInteractionEntityUuid() { return interactionEntityUuid; }
        public void setInteractionEntityUuid(UUID id) { this.interactionEntityUuid = id; }
        public List<UUID> getArmorStandUuids() { return armorStandUuids; }
        public void setArmorStandUuids(List<UUID> uuids) { this.armorStandUuids = uuids; }
    }
}