package ever.green.utils;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.logging.Level;

public class ItemSerializer {
    public static String toBase64(ItemStack[] items) {
        if (items == null) return "";
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
             BukkitObjectOutputStream dataOutput = new BukkitObjectOutputStream(outputStream)) {
            dataOutput.writeInt(items.length);
            for (ItemStack item : items) dataOutput.writeObject(item);
            dataOutput.flush();
            return Base64.getEncoder().encodeToString(outputStream.toByteArray());
        } catch (Exception e) {
            Bukkit.getLogger().log(Level.SEVERE, "[EvergreenGraves] Failed to serialize grave inventory!", e);
            return null;
        }
    }

    public static ItemStack[] fromBase64(String data) {
        if (data == null || data.isEmpty()) return new ItemStack[0];
        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(Base64.getDecoder().decode(data));
             BukkitObjectInputStream dataInput = new BukkitObjectInputStream(inputStream)) {
            int length = dataInput.readInt();
            if (length < 0 || length > 1024) {
                Bukkit.getLogger().severe("[EvergreenGraves] Refusing to deserialize corrupt grave inventory length: " + length);
                return new ItemStack[0];
            }
            ItemStack[] items = new ItemStack[length];
            for (int i = 0; i < items.length; i++) items[i] = (ItemStack) dataInput.readObject();
            return items;
        } catch (Exception e) {
            Bukkit.getLogger().log(Level.SEVERE, "[EvergreenGraves] Failed to deserialize grave inventory!", e);
            return new ItemStack[0];
        }
    }
}