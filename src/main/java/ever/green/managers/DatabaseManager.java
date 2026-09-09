package ever.green.managers;

import ever.green.Graves;
import ever.green.managers.GraveManager.Grave;
import ever.green.utils.ItemSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class DatabaseManager {
    private final Graves plugin;
    private Connection connection;

    public DatabaseManager(Graves plugin) { this.plugin = plugin; }

    public void connect() {
        try {
            File dbFile = new File(plugin.getDataFolder(), plugin.getConfigManager().getDatabaseFile());
            if (!dbFile.getParentFile().exists()) dbFile.getParentFile().mkdirs();
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
        } catch (Exception e) { plugin.getLogger().severe("SQLite connection failed: " + e.getMessage()); }
    }

    public void createTables() {
        String sql = "CREATE TABLE IF NOT EXISTS graves (id TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, owner_name TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, inventory_data TEXT NOT NULL, exp INTEGER NOT NULL);";
        try (Statement stmt = connection.createStatement()) { stmt.execute(sql); } catch (SQLException e) { e.printStackTrace(); }
    }

    public void saveGrave(Grave grave) {
        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            String sql = "INSERT OR REPLACE INTO graves VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, grave.getId()); ps.setString(2, grave.getOwnerUuid().toString());
                ps.setString(3, grave.getOwnerName()); ps.setString(4, grave.getLocation().getWorld().getName());
                ps.setDouble(5, grave.getLocation().getX()); ps.setDouble(6, grave.getLocation().getY());
                ps.setDouble(7, grave.getLocation().getZ()); ps.setFloat(8, grave.getLocation().getYaw());
                ps.setFloat(9, grave.getLocation().getPitch()); ps.setLong(10, grave.getCreatedAt());
                ps.setLong(11, grave.getExpiresAt()); ps.setString(12, ItemSerializer.toBase64(grave.getContents()));
                ps.setInt(13, grave.getExp()); ps.executeUpdate();
            } catch (SQLException e) { e.printStackTrace(); }
        });
    }

    public void deleteGrave(String id) {
        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM graves WHERE id = ?;")) {
                ps.setString(1, id); ps.executeUpdate();
            } catch (SQLException e) { e.printStackTrace(); }
        });
    }

    public List<Grave> loadAllGraves() {
        List<Grave> list = new ArrayList<>();
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery("SELECT * FROM graves;")) {
            while (rs.next()) {
                World world = Bukkit.getWorld(rs.getString("world"));
                if (world == null) continue;
                Location loc = new Location(world, rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"), rs.getFloat("yaw"), rs.getFloat("pitch"));
                list.add(new Grave(rs.getString("id"), UUID.fromString(rs.getString("owner_uuid")), rs.getString("owner_name"), loc, rs.getLong("created_at"), rs.getLong("expires_at"), ItemSerializer.fromBase64(rs.getString("inventory_data")), rs.getInt("exp")));
            }
        } catch (SQLException e) { e.printStackTrace(); }
        return list;
    }

    public void disconnect() {
        try { if (connection != null && !connection.isClosed()) connection.close(); } catch (SQLException e) { e.printStackTrace(); }
    }
}