package dev.oblivion.bn.storage;

import dev.oblivion.bn.OblivionPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;

public final class Store implements AutoCloseable {
    public record View(String name, String nick, boolean immortal, boolean banned, int deaths) {}
    public final YamlConfiguration data = new YamlConfiguration();
    private final OblivionPlugin plugin;
    private final Path file;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "oblivion-storage"); thread.setDaemon(true); return thread;
    });
    private volatile Map<UUID, View> views = Map.of();
    private volatile Map<UUID, Map<String, String>> bans = Map.of();
    private boolean scheduled;

    public Store(OblivionPlugin plugin) throws Exception {
        this.plugin = plugin;
        Files.createDirectories(plugin.getDataFolder().toPath());
        file = plugin.getDataFolder().toPath().resolve("data.yml");
        if (Files.exists(file)) data.load(file.toFile());
        ConfigurationSection players = data.getConfigurationSection("players");
        if (!plugin.getConfig().getBoolean("immortal.persist", true) && players != null) for (String key : players.getKeys(false)) data.set("players." + key + ".immortal", false);
        publish();
    }

    public String path(UUID id) { return "players." + id; }
    public View view(UUID id) { return views.get(id); }
    public Map<UUID, View> views() { return views; }
    public Map<String, String> ban(UUID id) { return bans.get(id); }
    public int bannedCount() { return bans.size(); }
    public int aliveCount() { return Math.max(0, views.size() - bans.size()); }

    public UUID find(String input) {
        try { UUID id = UUID.fromString(input); if (views.containsKey(id)) return id; }
        catch (IllegalArgumentException ignored) { }
        for (var entry : views.entrySet()) {
            View v = entry.getValue();
            if (v.name().equalsIgnoreCase(input) || (!v.nick().isBlank() && v.nick().equalsIgnoreCase(input))) return entry.getKey();
        }
        return null;
    }

    public void changed() {
        publish();
        if (scheduled || writer.isShutdown() || !plugin.isEnabled()) return;
        scheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> { scheduled = false; saveNow(); });
    }

    public void publish() {
        Map<UUID, View> nextViews = new HashMap<>();
        Map<UUID, Map<String, String>> nextBans = new HashMap<>();
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) for (String key : players.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                String p = path(id);
                boolean banned = data.getBoolean(p + ".banned", false);
                nextViews.put(id, new View(data.getString(p + ".name", key), data.getString(p + ".nick", ""),
                    data.getBoolean(p + ".immortal"), banned, data.getInt(p + ".deaths")));
                if (banned) {
                    Map<String, String> vars = new HashMap<>();
                    ConfigurationSection record = data.getConfigurationSection(p + ".death");
                    if (record != null) for (String field : record.getKeys(false)) vars.put(field, record.getString(field, ""));
                    vars.putIfAbsent("player", data.getString(p + ".name", key));
                    nextBans.put(id, Map.copyOf(vars));
                }
            } catch (IllegalArgumentException exception) { plugin.getLogger().warning("Invalid stored UUID: " + key); }
        }
        views = Map.copyOf(nextViews);
        bans = Map.copyOf(nextBans);
    }

    public void saveNow() {
        publish();
        if (writer.isShutdown()) return;
        String snapshot = data.saveToString();
        boolean persistImmortal = plugin.getConfig().getBoolean("immortal.persist", true);
        writer.execute(() -> {
            try {
                String content = snapshot;
                if (!persistImmortal) {
                    YamlConfiguration disk = new YamlConfiguration(); disk.loadFromString(snapshot);
                    ConfigurationSection players = disk.getConfigurationSection("players");
                    if (players != null) for (String key : players.getKeys(false)) disk.set("players." + key + ".immortal", false);
                    content = disk.saveToString();
                }
                atomicWrite(file, content);
            }
            catch (Exception exception) { plugin.getLogger().log(Level.SEVERE, "Cannot save data.yml", exception); }
        });
    }

    public void append(String name, String line) {
        if (writer.isShutdown()) return;
        String safe = line.replace('\n', ' ').replace('\r', ' ');
        writer.execute(() -> {
            try { Files.writeString(plugin.getDataFolder().toPath().resolve(name), safe + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
            catch (IOException exception) { plugin.getLogger().log(Level.WARNING, "Cannot append " + name, exception); }
        });
    }

    public static void atomicWrite(Path target, String value) throws IOException {
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temporary, value, StandardCharsets.UTF_8);
        try { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException exception) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    @Override public void close() {
        saveNow();
        writer.shutdown();
        try { if (!writer.awaitTermination(10, TimeUnit.SECONDS)) plugin.getLogger().severe("Storage flush exceeded 10 seconds; check data.yml."); }
        catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
    }
              }
