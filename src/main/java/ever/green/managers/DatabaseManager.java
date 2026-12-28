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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public class DatabaseManager {
    private final Graves plugin;
    private Connection connection;
    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "EvergreenGraves-DB");
        t.setDaemon(true);
        return t;
    });

    public DatabaseManager(Graves plugin) { this.plugin = plugin; }

    public void connect() {
        try {
            File dbFile = new File(plugin.getDataFolder(), plugin.getConfigManager().getDatabaseFile());
            if (!dbFile.getParentFile().exists()) dbFile.getParentFile().mkdirs();
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            try (Statement stmt = connection.createStatement()) {
                stmt.execute("PRAGMA busy_timeout = 5000;");
                stmt.execute("PRAGMA journal_mode = WAL;");
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "SQLite connection failed: " + e.getMessage(), e);
        }
    }

    public void createTables() {
        if (connection == null) return;
        String sql = "CREATE TABLE IF NOT EXISTS graves (id TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, owner_name TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, inventory_data TEXT NOT NULL, exp INTEGER NOT NULL);";
        try (Statement stmt = connection.createStatement()) {
            stmt.execute(sql);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to create graves table", e);
        }
    }

    public void saveGrave(Grave grave) {
        if (grave == null || grave.getLocation() == null || grave.getLocation().getWorld() == null) return;

        // Snapshot and serialize on the calling (main) thread before dispatching to the single-threaded DB executor
        final String serialized = ItemSerializer.toBase64(grave.getContents());
        if (serialized == null) {
            plugin.getLogger().severe("Aborting DB save for grave " + grave.getId() + " because inventory serialization failed!");
            return;
        }
        final String id = grave.getId();
        final String ownerUuid = grave.getOwnerUuid().toString();
        final String ownerName = grave.getOwnerName();
        final String worldName = grave.getLocation().getWorld().getName();
        final double x = grave.getLocation().getX();
        final double y = grave.getLocation().getY();
        final double z = grave.getLocation().getZ();
        final float yaw = grave.getLocation().getYaw();
        final float pitch = grave.getLocation().getPitch();
        final long createdAt = grave.getCreatedAt();
        final long expiresAt = grave.getExpiresAt();
        final int exp = grave.getExp();

        if (dbExecutor.isShutdown()) {
            executeSave(id, ownerUuid, ownerName, worldName, x, y, z, yaw, pitch, createdAt, expiresAt, serialized, exp);
            return;
        }
        dbExecutor.execute(() -> executeSave(id, ownerUuid, ownerName, worldName, x, y, z, yaw, pitch, createdAt, expiresAt, serialized, exp));
    }

    private void executeSave(String id, String ownerUuid, String ownerName, String worldName,
                             double x, double y, double z, float yaw, float pitch,
                             long createdAt, long expiresAt, String serialized, int exp) {
        if (connection == null) return;
        String sql = "INSERT OR REPLACE INTO graves VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, ownerUuid);
            ps.setString(3, ownerName);
            ps.setString(4, worldName);
            ps.setDouble(5, x);
            ps.setDouble(6, y);
            ps.setDouble(7, z);
            ps.setFloat(8, yaw);
            ps.setFloat(9, pitch);
            ps.setLong(10, createdAt);
            ps.setLong(11, expiresAt);
            ps.setString(12, serialized);
            ps.setInt(13, exp);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save grave " + id, e);
        }
    }

    public void deleteGrave(String id) {
        if (id == null) return;
        if (dbExecutor.isShutdown()) {
            executeDelete(id);
            return;
        }
        dbExecutor.execute(() -> executeDelete(id));
    }

    private void executeDelete(String id) {
        if (connection == null) return;
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM graves WHERE id = ?;")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to delete grave " + id, e);
        }
    }

    public List<Grave> loadAllGraves() {
        List<Grave> list = new ArrayList<>();
        if (connection == null) return list;
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery("SELECT * FROM graves;")) {
            while (rs.next()) {
                World world = Bukkit.getWorld(rs.getString("world"));
                if (world == null) continue;
                Location loc = new Location(world, rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"), rs.getFloat("yaw"), rs.getFloat("pitch"));
                list.add(new Grave(rs.getString("id"), UUID.fromString(rs.getString("owner_uuid")), rs.getString("owner_name"), loc, rs.getLong("created_at"), rs.getLong("expires_at"), ItemSerializer.fromBase64(rs.getString("inventory_data")), rs.getInt("exp")));
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to load graves from SQLite", e);
        }
        return list;
    }

    public void disconnect() {
        dbExecutor.shutdown();
        try {
            if (!dbExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Timed out waiting for pending SQLite grave writes to finish.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (connection != null && !connection.isClosed()) connection.close();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to close SQLite connection", e);
        }
    }
}