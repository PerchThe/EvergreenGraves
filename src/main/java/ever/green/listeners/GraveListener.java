package ever.green.listeners;

import ever.green.managers.ConfigManager;
import ever.green.managers.GraveManager;
import ever.green.managers.GraveManager.Grave;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

public class GraveListener implements Listener {

    private final GraveManager graveManager;
    private final ConfigManager configManager;

    public GraveListener(GraveManager graveManager, ConfigManager configManager) {
        this.graveManager = graveManager;
        this.configManager = configManager;
    }

    private boolean isCompass(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        NamespacedKey isCompassKey = new NamespacedKey(graveManager.getPlugin(), "is_compass");
        return item.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE);
    }

    private int calculateTotalExperience(Player player) {
        int level = player.getLevel();
        int points = 0;
        if (level <= 16) {
            points = (level * level) + (6 * level);
        } else if (level <= 31) {
            points = (int) (2.5 * (level * level) - (40.5 * level) + 360);
        } else {
            points = (int) (4.5 * (level * level) - (162.5 * level) + 2220);
        }
        points += Math.round(player.getExp() * player.getExpToLevel());
        return points;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        List<Grave> graves = graveManager.getGravesByPlayer(player.getUniqueId());
        if (graves.isEmpty()) return;

        for (ItemStack item : player.getInventory().getContents()) {
            if (isCompass(item)) return;
        }

        ItemStack compass = graveManager.createRecoveryCompass(graves.get(0));
        player.getInventory().addItem(compass);
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();

        if (isCompass(player.getInventory().getItemInMainHand()) || isCompass(player.getInventory().getItemInOffHand())) {
            if (event.getRightClicked() instanceof ItemFrame || event.getRightClicked() instanceof ArmorStand) {
                event.setCancelled(true);
                return;
            }
        }

        Grave grave = graveManager.getByInteraction(event.getRightClicked().getUniqueId());
        if (grave == null) return;
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;
        triggerClaim(player, grave);
    }

    @EventHandler
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        Player player = event.getPlayer();
        if (isCompass(player.getInventory().getItemInMainHand()) || isCompass(player.getInventory().getItemInOffHand())) {
            if (event.getRightClicked() instanceof ArmorStand) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof org.bukkit.entity.Interaction interaction) {
            Grave grave = graveManager.getByInteraction(interaction.getUniqueId());
            if (grave != null) {
                event.setCancelled(true);
                if (event.getDamager() instanceof Player player) {
                    triggerClaim(player, grave);
                }
            }
        }
    }

    @EventHandler
    public void onBlockInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.PLAYER_HEAD) return;

        Grave grave = graveManager.getByBlockLocation(block.getLocation());
        if (grave == null) return;

        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;
        triggerClaim(event.getPlayer(), grave);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.PLAYER_HEAD) return;

        Grave grave = graveManager.getByBlockLocation(block.getLocation());
        if (grave == null) return;

        event.setCancelled(true);
        triggerClaim(event.getPlayer(), grave);
    }

    private boolean isGraveOrSupportBlock(Block block) {
        if (block == null) return false;
        if (graveManager.getByBlockLocation(block.getLocation()) != null) return true;
        return graveManager.getByBlockLocation(block.getRelative(BlockFace.UP).getLocation()) != null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGraveEntityEnvironmentalDamage(EntityDamageEvent event) {
        if (graveManager.isGraveEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isGraveOrSupportBlock);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isGraveOrSupportBlock);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPhysics(BlockPhysicsEvent event) {
        if (graveManager.getByBlockLocation(event.getBlock().getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (isGraveOrSupportBlock(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (isGraveOrSupportBlock(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        if (graveManager.getByBlockLocation(event.getToBlock().getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (isGraveOrSupportBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block target = event.getBlock();
        Block clicked = event.getBlockClicked();
        Block relative = clicked.getRelative(event.getBlockFace());
        if (graveManager.getByBlockLocation(target.getLocation()) != null
                || graveManager.getByBlockLocation(clicked.getLocation()) != null
                || graveManager.getByBlockLocation(relative.getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    private void triggerClaim(Player player, Grave grave) {
        if (graveManager.isPlayerInExternalEditor(player)) {
            player.sendMessage(ColorUtil.parse("&#ff5555You cannot claim a grave while in an editor mode. Exit your editor first!"));
            return;
        }
        if (player.getUniqueId().equals(grave.getOwnerUuid()) || player.hasPermission("evergreen.graves.loototherpeoplesgraves")) {
            graveManager.claimGrave(player, grave);
        } else {
            String msg = configManager.getPrefixedString("cannot-loot").replace("%owner%", grave.getOwnerName());
            player.sendMessage(ColorUtil.parse(msg));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();

        if (player.hasPermission("evergreen.graves.donotspawnagrave")) {
            event.setKeepInventory(false);
            event.setKeepLevel(false);
            event.getDrops().clear();
            event.getItemsToKeep().clear();
            event.setDroppedExp(0);
            player.getInventory().clear();
            return;
        }

        if (player.hasPermission("evergreen.graves.keepinventory")) {
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.getDrops().clear();
            event.setDroppedExp(0);

            String bypassMsg = configManager.getRawString("kept-inventory-permission");
            if (bypassMsg != null && !bypassMsg.isEmpty()) {
                Bukkit.getScheduler().runTaskLater(graveManager.getPlugin(), () -> {
                    player.sendMessage(ColorUtil.parse(configManager.getPrefixedString("kept-inventory-permission")));
                }, 1L);
            }
            return;
        }

        if (event.getKeepInventory()) {
            return;
        }

        NamespacedKey isCompassKey = new NamespacedKey(graveManager.getPlugin(), "is_compass");

        event.getDrops().removeIf(item -> item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE));
        event.getItemsToKeep().removeIf(item -> item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE));

        // Build grave contents strictly from event.getDrops() so Curse of Vanishing, soulbound items
        // (in event.getItemsToKeep()), and cursor items are handled accurately without dupes or wipes.
        ItemStack[] invContents = player.getInventory().getContents();
        ItemStack[] slotted = new ItemStack[invContents.length];
        boolean[] slotUsed = new boolean[invContents.length];
        List<ItemStack> extraDrops = new ArrayList<>();
        boolean hasItems = false;

        for (ItemStack drop : event.getDrops()) {
            if (drop == null || drop.getType().isAir() || isCompass(drop)) continue;
            hasItems = true;
            int matchedSlot = -1;
            for (int i = 0; i < invContents.length; i++) {
                if (!slotUsed[i] && invContents[i] != null && invContents[i].equals(drop)) {
                    matchedSlot = i;
                    break;
                }
            }
            if (matchedSlot >= 0) {
                slotted[matchedSlot] = drop.clone();
                slotUsed[matchedSlot] = true;
            } else {
                extraDrops.add(drop.clone());
            }
        }

        ItemStack[] dropsToSave = new ItemStack[slotted.length + extraDrops.size()];
        System.arraycopy(slotted, 0, dropsToSave, 0, slotted.length);
        for (int i = 0; i < extraDrops.size(); i++) {
            dropsToSave[slotted.length + i] = extraDrops.get(i);
        }

        double xpPercent = graveManager.getPlugin().getConfig().getDouble("settings.xp-retention-percent", 90.0) / 100.0;
        int expToSave = (int) Math.round(calculateTotalExperience(player) * Math.max(0.0, Math.min(1.0, xpPercent)));

        if (!hasItems && expToSave <= 0) return;

        int maxGraves = graveManager.getPlugin().getConfig().getInt("settings.max-active-graves", 3);
        if (graveManager.getGravesByPlayer(player.getUniqueId()).size() >= maxGraves) {
            String rawMsg = graveManager.getPlugin().getConfig().getString("messages.max-graves-reached", "&#7db597You have reached the active grave limit (&#48ab76%max%&#7db597)! Your items dropped normally.");
            String prefix = graveManager.getPlugin().getConfig().getString("messages.prefix", "");

            Bukkit.getScheduler().runTaskLater(graveManager.getPlugin(), () -> {
                player.sendMessage(ColorUtil.parse(prefix + rawMsg.replace("%max%", String.valueOf(maxGraves))));
            }, 1L);

            return;
        }

        Location safeLoc = graveManager.findSafeLocation(player.getLocation(), player);
        if (safeLoc == null) {
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.getDrops().clear();
            event.setDroppedExp(0);

            Bukkit.getScheduler().runTaskLater(graveManager.getPlugin(), () -> {
                player.sendMessage(ColorUtil.parse(configManager.getPrefixedString("kept-inventory")));
            }, 1L);
            return;
        }

        event.setKeepInventory(false);
        event.setKeepLevel(false);
        event.getDrops().clear();
        event.setDroppedExp(0);

        Grave grave = graveManager.createGrave(player, safeLoc, dropsToSave, expToSave);
        Location centerLoc = safeLoc.clone().add(0.5, 0.5, 0.5);

        String deathMsgRaw = configManager.getPrefixedString("death-notice")
                .replace("%x%", String.valueOf(centerLoc.getBlockX()))
                .replace("%y%", String.valueOf(centerLoc.getBlockY()))
                .replace("%z%", String.valueOf(centerLoc.getBlockZ()))
                .replace("%world%", centerLoc.getWorld().getName());

        String coordsStr = centerLoc.getBlockX() + " " + centerLoc.getBlockY() + " " + centerLoc.getBlockZ();
        Component message = ColorUtil.parse(deathMsgRaw);
        if (player.hasPermission("essentials.tppos")) {
            String tpposCmd = "/tppos " + coordsStr + " " + centerLoc.getWorld().getName();
            message = message
                    .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto autofill &#48ab76" + tpposCmd)))
                    .clickEvent(ClickEvent.suggestCommand(tpposCmd));
        } else {
            message = message
                    .hoverEvent(HoverEvent.showText(ColorUtil.parse("&#7db597Click here &fto copy &#48ab76" + coordsStr)))
                    .clickEvent(ClickEvent.copyToClipboard(coordsStr));
        }

        Component shareButton = ColorUtil.parse(" &#48ab76[SHARE]")
                .hoverEvent(HoverEvent.showText(ColorUtil.parse(configManager.getRawString("share-hover"))))
                .clickEvent(ClickEvent.runCommand("/graves share " + grave.getId()));

        Component tpButton = Component.empty();
        if (player.hasPermission("evergreen.graves.tp") || player.hasPermission("graves.tp")) {
            tpButton = ColorUtil.parse(" &#48ab76[TP]")
                    .hoverEvent(HoverEvent.showText(Component.text("Teleport to this grave")))
                    .clickEvent(ClickEvent.runCommand("/graves tp " + grave.getId()));
        }

        player.sendMessage(message.append(shareButton).append(tpButton));
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        NamespacedKey isCompassKey = new NamespacedKey(graveManager.getPlugin(), "is_compass");

        for (int i = 0; i < player.getInventory().getSize(); i++) {
            ItemStack item = player.getInventory().getItem(i);
            if (item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(isCompassKey, PersistentDataType.BYTE)) {
                player.getInventory().setItem(i, null);
            }
        }

        List<Grave> graves = graveManager.getGravesByPlayer(player.getUniqueId());
        if (graves.isEmpty()) return;

        ItemStack compass = graveManager.createRecoveryCompass(graves.get(0));
        player.getInventory().addItem(compass);
    }

    @EventHandler
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        ItemStack item = event.getItemDrop().getItemStack();
        if (isCompass(item)) {
            event.getItemDrop().remove();
            event.getPlayer().sendMessage(ColorUtil.parse(configManager.getPrefixedString("compass-vanished")));
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        boolean clickedNonPlayer = event.getClickedInventory() != null && event.getClickedInventory().getType() != InventoryType.PLAYER;

        ItemStack current = event.getCurrentItem();
        if (isCompass(current) && clickedNonPlayer) {
            event.setCancelled(true);
            return;
        }

        ItemStack cursor = event.getCursor();
        if (isCompass(cursor) && clickedNonPlayer) {
            event.setCancelled(true);
            return;
        }

        if (event.getClick() == ClickType.NUMBER_KEY && clickedNonPlayer && event.getWhoClicked() instanceof Player player) {
            int btn = event.getHotbarButton();
            if (btn >= 0 && btn < 9 && isCompass(player.getInventory().getItem(btn))) {
                event.setCancelled(true);
                return;
            }
        }

        if (event.getClick() == ClickType.SWAP_OFFHAND && clickedNonPlayer && event.getWhoClicked() instanceof Player player) {
            if (isCompass(player.getInventory().getItemInOffHand())) {
                event.setCancelled(true);
                return;
            }
        }

        if (event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY && isCompass(current)) {
            if (event.getView().getTopInventory().getType() != InventoryType.CRAFTING) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        ItemStack dragged = event.getOldCursor();
        if (isCompass(dragged)) {
            for (int rawSlot : event.getRawSlots()) {
                if (rawSlot < event.getView().getTopInventory().getSize() && event.getView().getTopInventory().getType() != InventoryType.CRAFTING) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }
}