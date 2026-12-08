package dev.oblivion.bn.cinema;

import dev.oblivion.bn.OblivionPlugin;
import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import java.util.*;

public final class CinemaService implements Listener {
    private final OblivionPlugin plugin;
    public CinemaService(OblivionPlugin plugin) { this.plugin = plugin; }
    private String path(Player player) { return plugin.store.path(player.getUniqueId()); }
    public boolean frozen(Player player) { return plugin.module("cinema") && plugin.store.data.getBoolean(path(player) + ".frozen"); }
    public boolean vanished(Player player) { return plugin.module("cinema") && plugin.store.data.getBoolean(path(player) + ".vanished"); }

    public void reload() {
        for (Player target : Bukkit.getOnlinePlayers()) for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(target)) continue;
            if (vanished(target) && !viewer.hasPermission("oblivion.vanish.see")) viewer.hidePlayer(plugin, target);
            else viewer.showPlayer(plugin, target);
        }
    }

    public void onConnect(Player player) {
        if (plugin.store.data.getBoolean(path(player) + ".camera.active")) restoreCamera(player);
        if (plugin.module("cinema")) {
            if (plugin.store.data.getBoolean(path(player) + ".fly")) player.setAllowFlight(true);
            float speed = (float) plugin.store.data.getDouble(path(player) + ".fly-speed", player.getFlySpeed());
            player.setFlySpeed(Math.max(.01f, Math.min(1f, speed)));
        }
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player)) continue;
            if (vanished(other) && !player.hasPermission("oblivion.vanish.see")) player.hidePlayer(plugin, other);
            if (vanished(player) && !other.hasPermission("oblivion.vanish.see")) other.hidePlayer(plugin, player);
        }
    }

    public void freeze(Player player, boolean state) { plugin.store.data.set(path(player) + ".frozen", state); plugin.store.changed(); }

    public void vanish(Player player, boolean state) {
        plugin.store.data.set(path(player) + ".vanished", state); plugin.store.changed();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(player)) continue;
            if (state && !viewer.hasPermission("oblivion.vanish.see")) viewer.hidePlayer(plugin, player);
            else viewer.showPlayer(plugin, player);
        }
        if (plugin.getConfig().getBoolean("cinema.fake-vanish-messages")) Bukkit.broadcast(plugin.messages.render(state ? "quit" : "join", Map.of("player", plugin.profiles.display(player.getUniqueId()))));
    }

    public void camera(Player player) {
        String root = path(player) + ".camera";
        if (plugin.store.data.getBoolean(root + ".active")) { restoreCamera(player); return; }
        savePosition(root + ".position", player);
        plugin.store.data.set(root + ".mode", player.getGameMode().name());
        plugin.store.data.set(root + ".allow-flight", player.getAllowFlight());
        plugin.store.data.set(root + ".flying", player.isFlying());
        plugin.store.data.set(root + ".speed", player.getFlySpeed());
        plugin.store.data.set(root + ".active", true);
        player.setGameMode(GameMode.SPECTATOR);
        player.setFlySpeed((float) Math.max(.01, Math.min(1, plugin.getConfig().getDouble("cinema.camera-fly-speed", .1))));
        plugin.store.changed();
    }

    private void restoreCamera(Player player) {
        String root = path(player) + ".camera";
        GameMode mode;
        try { mode = GameMode.valueOf(plugin.store.data.getString(root + ".mode", "SURVIVAL")); }
        catch (IllegalArgumentException exception) { mode = GameMode.SURVIVAL; }
        player.setGameMode(mode);
        player.setAllowFlight(plugin.store.data.getBoolean(root + ".allow-flight") || mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR);
        if (player.getAllowFlight()) player.setFlying(plugin.store.data.getBoolean(root + ".flying"));
        player.setFlySpeed((float) Math.max(.01, Math.min(1, plugin.store.data.getDouble(root + ".speed", .1))));
        Location location = position(root + ".position");
        if (location != null) player.teleportAsync(location).exceptionally(error -> { plugin.getLogger().warning("Camera return: " + error.getMessage()); return false; });
        plugin.store.data.set(root + ".active", false);
        plugin.store.changed();
    }

    private void savePosition(String root, Player player) {
        Location location = player.getLocation();
        plugin.store.data.set(root + ".world", player.getWorld().getUID().toString());
        plugin.store.data.set(root + ".x", location.getX()); plugin.store.data.set(root + ".y", location.getY()); plugin.store.data.set(root + ".z", location.getZ());
        plugin.store.data.set(root + ".yaw", location.getYaw()); plugin.store.data.set(root + ".pitch", location.getPitch());
    }

    private Location position(String root) {
        String worldId = plugin.store.data.getString(root + ".world", "");
        World world;
        try { world = Bukkit.getWorld(UUID.fromString(worldId)); }
        catch (IllegalArgumentException exception) { return null; }
        if (world == null) return null;
        return new Location(world, plugin.store.data.getDouble(root + ".x"), plugin.store.data.getDouble(root + ".y"), plugin.store.data.getDouble(root + ".z"), (float) plugin.store.data.getDouble(root + ".yaw"), (float) plugin.store.data.getDouble(root + ".pitch"));
    }

    public void saveScene(String name) {
        checkSceneName(name);
        plugin.store.data.set("scenes." + name, null);
        for (Player player : Bukkit.getOnlinePlayers()) savePosition("scenes." + name + "." + player.getUniqueId(), player);
        plugin.store.changed();
    }

    public int loadScene(String name) {
        checkSceneName(name);
        ConfigurationSection section = plugin.store.data.getConfigurationSection("scenes." + name);
        if (section == null) throw new IllegalArgumentException("Scene not found: " + name);
        int count = 0;
        for (String key : section.getKeys(false)) {
            Player player;
            try { player = Bukkit.getPlayer(UUID.fromString(key)); }
            catch (IllegalArgumentException exception) { continue; }
            if (player == null) continue;
            Location location = position("scenes." + name + "." + key);
            if (location == null) continue;
            player.teleportAsync(location).exceptionally(error -> { plugin.getLogger().warning("Scene teleport: " + error.getMessage()); return false; });
            count++;
        }
        return count;
    }

    public List<String> scenes() {
        ConfigurationSection section = plugin.store.data.getConfigurationSection("scenes");
        return section == null ? List.of() : section.getKeys(false).stream().sorted().toList();
    }
    private void checkSceneName(String name) { if (!name.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("Scene name must be 1-32 letters, numbers, _ or -"); }

    @EventHandler(priority = EventPriority.NORMAL)
    public void join(PlayerJoinEvent event) {
        onConnect(event.getPlayer());
        if (plugin.module("cinema") && (plugin.getConfig().getBoolean("cinema.hide-join") || vanished(event.getPlayer()))) event.joinMessage(null);
        else if (plugin.module("identity") && event.joinMessage() != null) event.joinMessage(plugin.messages.render("join", Map.of("player", plugin.profiles.display(event.getPlayer().getUniqueId()))));
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void quit(PlayerQuitEvent event) {
        if (plugin.module("cinema") && (plugin.getConfig().getBoolean("cinema.hide-quit") || vanished(event.getPlayer()))) event.quitMessage(null);
        else if (plugin.module("identity") && event.quitMessage() != null) event.quitMessage(plugin.messages.render("quit", Map.of("player", plugin.profiles.display(event.getPlayer().getUniqueId()))));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void advancement(PlayerAdvancementDoneEvent event) { if (plugin.module("cinema") && plugin.getConfig().getBoolean("cinema.hide-advancements")) event.message(null); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || !frozen(event.getPlayer()) || event.getTo() == null) return;
        boolean movement = plugin.getConfig().getBoolean("freeze.movement", true), rotation = plugin.getConfig().getBoolean("freeze.rotation");
        Location from = event.getFrom(), to = event.getTo();
        if ((!movement || from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) && (!rotation || from.getYaw() == to.getYaw() && from.getPitch() == to.getPitch())) return;
        Location result = movement ? from.clone() : to.clone();
        result.setYaw(rotation ? from.getYaw() : to.getYaw()); result.setPitch(rotation ? from.getPitch() : to.getPitch()); event.setTo(result);
    }

    @EventHandler(ignoreCancelled = true) public void breakBlock(BlockBreakEvent event) { if (frozen(event.getPlayer()) && plugin.getConfig().getBoolean("freeze.blocks", true)) event.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void place(BlockPlaceEvent event) { if (frozen(event.getPlayer()) && plugin.getConfig().getBoolean("freeze.blocks", true)) event.setCancelled(true); }
    @EventHandler public void interact(PlayerInteractEvent event) { if (frozen(event.getPlayer()) && plugin.getConfig().getBoolean("freeze.interactions", true)) event.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void interactEntity(PlayerInteractEntityEvent event) { if (frozen(event.getPlayer()) && plugin.getConfig().getBoolean("freeze.interactions", true)) event.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void drop(PlayerDropItemEvent event) { if (frozen(event.getPlayer()) && plugin.getConfig().getBoolean("freeze.interactions", true)) event.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void inventory(InventoryClickEvent event) { if (event.getWhoClicked() instanceof Player player && frozen(player) && plugin.getConfig().getBoolean("freeze.interactions", true)) event.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void drag(InventoryDragEvent event) { if (event.getWhoClicked() instanceof Player player && frozen(player) && plugin.getConfig().getBoolean("freeze.interactions", true)) event.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (!plugin.getConfig().getBoolean("freeze.damage", true)) return;
        if (event.getEntity() instanceof Player player && frozen(player)) event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent attack) {
            if (attack.getDamager() instanceof Player player && frozen(player)) event.setCancelled(true);
            if (attack.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter && frozen(shooter)) event.setCancelled(true);
        }
    }

    public void close() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            for (Player viewer : Bukkit.getOnlinePlayers()) if (!viewer.equals(player)) viewer.showPlayer(plugin, player);
        }
    }
          }
