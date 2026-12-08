package dev.oblivion.bn.hardcore;

import dev.oblivion.bn.OblivionPlugin;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class LifeService implements Listener {
    public final Set<UUID> pending = ConcurrentHashMap.newKeySet();
    private final OblivionPlugin plugin;
    private final NamespacedKey fireworkKey;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private volatile boolean enabled;
    private volatile boolean immortalEnabled;

    public LifeService(OblivionPlugin plugin) { this.plugin = plugin; fireworkKey = new NamespacedKey(plugin, "decoration"); }
    public void reload() {
        enabled = plugin.module("hardcore") && plugin.getConfig().getBoolean("deathban.enabled", true);
        immortalEnabled = plugin.module("immortal");
        if (plugin.module("hardcore") && plugin.getConfig().getBoolean("deathban.force-hard", true)) Bukkit.getWorlds().forEach(world -> world.setDifficulty(Difficulty.HARD));
    }
    public boolean enabled() { return enabled; }
    public void toggle() { plugin.getConfig().set("deathban.enabled", !enabled); plugin.saveConfig(); reload(); }
    public boolean immortal(UUID id) { var view = plugin.store.view(id); return immortalEnabled && view != null && view.immortal(); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prelogin(AsyncPlayerPreLoginEvent event) {
        Map<String, String> ban = plugin.store.ban(event.getUniqueId());
        if (ban != null) event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, deathComponent("rejoin", ban));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent attack && attack.getDamager() instanceof Firework firework && firework.getPersistentDataContainer().has(fireworkKey, PersistentDataType.BYTE)) { event.setCancelled(true); return; }
        if (!(event.getEntity() instanceof Player player)) return;
        if (immortal(player.getUniqueId()) && plugin.getConfig().getString("immortal.mode", "INVULNERABLE").equalsIgnoreCase("INVULNERABLE")) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void resurrect(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player && plugin.module("hardcore") && !plugin.getConfig().getBoolean("deathban.totem-saves", true)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        Player player = event.getPlayer(); UUID id = player.getUniqueId();
        if (immortal(id) && !plugin.getConfig().getString("immortal.mode", "INVULNERABLE").equalsIgnoreCase("BAN_ONLY")) {
            event.setCancelled(true);
            double maximum = Objects.requireNonNull(player.getAttribute(Attribute.MAX_HEALTH)).getValue();
            event.setReviveHealth(Math.max(.5, Math.min(maximum, plugin.getConfig().getDouble("immortal.revive-health", 1))));
            player.setFireTicks(0); player.setFallDistance(0);
            return;
        }
        Component death = event.deathMessage();
        if (death == null) death = Component.translatable("death.attack.generic", player.displayName());
        String original = plugin.profiles.original(id), shown = plugin.profiles.display(id);
        death = death.replaceText(builder -> builder.matchLiteral(original).replacement(Component.text(shown)));
        event.deathMessage(plugin.getConfig().getBoolean("cinema.hide-death") ? null : death);
        event.setShowDeathMessages(!plugin.getConfig().getBoolean("cinema.hide-death"));
        if (plugin.module("hardcore") && !plugin.getConfig().getBoolean("deathban.drop-items", true)) { event.getDrops().clear(); event.setKeepInventory(false); }
        Map<String, String> vars = variables(player, death, event.getDamageSource());
        String path = plugin.store.path(id);
        plugin.store.data.set(path + ".deaths", plugin.store.data.getInt(path + ".deaths") + 1);
        if (plugin.getConfig().getBoolean("logging.deaths", true)) plugin.store.append("deaths.log", vars.get("date") + " | " + original + " | nick=" + shown + " | " + vars.get("cause") + " | " + vars.get("world") + " " + vars.get("x") + " " + vars.get("y") + " " + vars.get("z") + " | " + GsonComponentSerializer.gson().serialize(death));
        if (plugin.module("hardcore")) {
            effects(player.getLocation(), vars, false);
            if (plugin.getConfig().getBoolean("deathban.drop-head")) {
                ItemStack head = new ItemStack(Material.PLAYER_HEAD); SkullMeta meta = (SkullMeta) head.getItemMeta();
                meta.setOwningPlayer(player); head.setItemMeta(meta); player.getWorld().dropItemNaturally(player.getLocation(), head);
            }
        }
        webhook(vars, death);
        if (enabled && !immortal(id) && !bypass(player)) {
            pending.add(id);
            plugin.store.data.set(path + ".banned", true);
            for (var entry : vars.entrySet()) plugin.store.data.set(path + ".death." + entry.getKey(), entry.getValue());
            Component kick = deathComponent("kick", vars);
            long delay = Math.max(1, Math.min(200, plugin.getConfig().getLong("deathban.kick-delay-ticks", 1)));
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (player.isOnline() && pending.contains(id) && plugin.store.ban(id) != null) player.kick(kick); }, delay);
        }
        plugin.store.changed();
    }

    private boolean bypass(Player player) {
        if (player.hasPermission("oblivion.bypass")) return true;
        for (String value : plugin.getConfig().getStringList("deathban.exceptions")) if (value.equalsIgnoreCase(plugin.profiles.original(player.getUniqueId())) || value.equalsIgnoreCase(player.getUniqueId().toString())) return true;
        return false;
    }

    private Map<String, String> variables(Player player, Component death, org.bukkit.damage.DamageSource source) {
        Location location = player.getLocation();
        Map<String, String> vars = new HashMap<>();
        vars.put("player", plugin.profiles.display(player.getUniqueId()));
        Entity killer = source.getCausingEntity();
        vars.put("killer", killer instanceof Player other ? plugin.profiles.display(other.getUniqueId()) : killer == null ? "environment" : killer.getName());
        vars.put("cause", player.getLastDamageCause() == null ? "UNKNOWN" : player.getLastDamageCause().getCause().name());
        vars.put("death_message", plugin.messages.plain(death));
        vars.put("component", GsonComponentSerializer.gson().serialize(death));
        vars.put("date", Instant.now().toString()); vars.put("world", player.getWorld().getName());
        vars.put("x", String.valueOf(location.getBlockX())); vars.put("y", String.valueOf(location.getBlockY())); vars.put("z", String.valueOf(location.getBlockZ()));
        return Map.copyOf(vars);
    }

    private Component deathComponent(String key, Map<String, String> vars) {
        Map<String, String> copy = new HashMap<>(vars); copy.remove("death_message");
        Component death;
        try { death = GsonComponentSerializer.gson().deserialize(vars.getOrDefault("component", "")); }
        catch (RuntimeException exception) { death = Component.text(vars.getOrDefault("death_message", "")); }
        Component replacement = death;
        return plugin.messages.render(key, copy).replaceText(builder -> builder.matchLiteral("{death_message}").replacement(replacement));
    }

    public void unban(UUID id) {
        plugin.store.data.set(plugin.store.path(id) + ".banned", false);
        plugin.store.data.set(plugin.store.path(id) + ".revive", true);
        pending.remove(id); plugin.store.changed();
        Player player = Bukkit.getPlayer(id);
        if (player != null) revive(player);
    }

    private void revive(Player player) {
        UUID id = player.getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || plugin.store.ban(id) != null) return;
            if (player.isDead()) player.spigot().respawn();
            if (!player.isDead()) {
                if (player.getGameMode() == GameMode.SPECTATOR && !plugin.store.data.getBoolean(plugin.store.path(id) + ".camera.active")) player.setGameMode(GameMode.SURVIVAL);
                player.setHealth(Objects.requireNonNull(player.getAttribute(Attribute.MAX_HEALTH)).getValue());
                player.setFoodLevel(20); player.setFireTicks(0); player.setFallDistance(0);
                plugin.store.data.set(plugin.store.path(id) + ".revive", false); plugin.store.changed();
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void join(PlayerJoinEvent event) { if (plugin.store.data.getBoolean(plugin.store.path(event.getPlayer().getUniqueId()) + ".revive")) revive(event.getPlayer()); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void kick(PlayerKickEvent event) {
        if (pending.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(false);
            if (plugin.getConfig().getBoolean("deathban.force-quit-message", true)) event.leaveMessage(plugin.messages.render("quit", Map.of("player", plugin.profiles.display(event.getPlayer().getUniqueId()))));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!pending.contains(id)) return;
        if (plugin.getConfig().getBoolean("deathban.force-quit-message", true)) event.quitMessage(plugin.messages.render("quit", Map.of("player", plugin.profiles.display(id))));
        Bukkit.getScheduler().runTaskLater(plugin, () -> pending.remove(id), 1L);
    }

    @EventHandler public void world(WorldLoadEvent event) { if (plugin.module("hardcore") && plugin.getConfig().getBoolean("deathban.force-hard", true)) event.getWorld().setDifficulty(Difficulty.HARD); }

    public void fake(String name, String cause, Location location, String killer) {
        var causes = plugin.getConfig().getConfigurationSection("events.causes");
        List<String> keys = causes == null ? List.of() : new ArrayList<>(causes.getKeys(false));
        if (cause == null || cause.isBlank()) cause = keys.isEmpty() ? "generic" : keys.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(keys.size()));
        String template = plugin.getConfig().getString("events.causes." + cause);
        if (template == null) throw new IllegalArgumentException("Unknown death cause: " + cause);
        Map<String, String> vars = Map.of("player", name, "killer", killer);
        Bukkit.broadcast(plugin.messages.raw(template, vars));
        effects(location, vars, true);
        if (plugin.getConfig().getBoolean("events.fake-kick-sequence", true)) Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.broadcast(plugin.messages.render("quit", vars)), 1L);
    }

    public void effects(Location location, Map<String, String> vars, boolean fake) {
        if (location == null || location.getWorld() == null) return;
        boolean sound = plugin.getConfig().getBoolean("deathban.sound.enabled", true) && (!fake || plugin.getConfig().getBoolean("events.sound", true));
        if (sound) {
            String audience = plugin.getConfig().getString("deathban.sound.audience", "ALL").toUpperCase(Locale.ROOT);
            SoundCategory category;
            try { category = SoundCategory.valueOf(plugin.getConfig().getString("deathban.sound.category", "MASTER").toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException exception) { category = SoundCategory.MASTER; }
            float volume = (float) Math.max(0, Math.min(10, plugin.getConfig().getDouble("deathban.sound.volume", 1)));
            float pitch = (float) Math.max(.5, Math.min(2, plugin.getConfig().getDouble("deathban.sound.pitch", 1)));
            double radius = Math.max(1, plugin.getConfig().getDouble("deathban.sound.radius", 128));
            for (Player listener : Bukkit.getOnlinePlayers()) {
                if (!audience.equals("ALL") && !listener.getWorld().equals(location.getWorld())) continue;
                if (audience.equals("RADIUS") && listener.getLocation().distanceSquared(location) > radius * radius) continue;
                listener.playSound(audience.equals("ALL") ? listener.getLocation() : location, plugin.getConfig().getString("deathban.sound.name", "entity.wither.death"), category, volume, pitch);
            }
        }
        if (plugin.getConfig().getBoolean("deathban.effects.lightning")) location.getWorld().strikeLightningEffect(location);
        if (plugin.getConfig().getBoolean(fake ? "events.title" : "deathban.effects.title")) {
            Title title = Title.title(plugin.messages.render("death-title", vars), plugin.messages.render("death-subtitle", vars), Title.Times.times(
                Duration.ofMillis(Math.max(0, plugin.getConfig().getLong("deathban.effects.title-fade-in", 10)) * 50),
                Duration.ofMillis(Math.max(0, plugin.getConfig().getLong("deathban.effects.title-stay", 50)) * 50),
                Duration.ofMillis(Math.max(0, plugin.getConfig().getLong("deathban.effects.title-fade-out", 15)) * 50)));
            Bukkit.getOnlinePlayers().forEach(player -> player.showTitle(title));
        }
        if (plugin.getConfig().getBoolean("deathban.effects.particles")) {
            Particle particle;
            try { particle = Particle.valueOf(plugin.getConfig().getString("deathban.effects.particle", "SOUL").toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException exception) { particle = Particle.SOUL; }
            if (particle.getDataType() == Void.class) location.getWorld().spawnParticle(particle, location.clone().add(0, 1, 0), Math.max(1, Math.min(500, plugin.getConfig().getInt("deathban.effects.particle-count", 30))), .5, 1, .5, .03);
        }
        if (plugin.getConfig().getBoolean("deathban.effects.firework")) {
            Firework firework = location.getWorld().spawn(location, Firework.class);
            firework.getPersistentDataContainer().set(fireworkKey, PersistentDataType.BYTE, (byte) 1);
            var meta = firework.getFireworkMeta(); meta.setPower(0); meta.addEffect(FireworkEffect.builder().withColor(Color.LIME).with(FireworkEffect.Type.BALL).build()); firework.setFireworkMeta(meta);
            Bukkit.getScheduler().runTaskLater(plugin, firework::detonate, 2L);
        }
    }

    private void webhook(Map<String, String> vars, Component death) {
        if (!plugin.getConfig().getBoolean("discord.enabled")) return;
        String url = plugin.getConfig().getString("discord.webhook-url", "");
        if (!url.matches("https://(?:discord\\.com|discordapp\\.com)/api/webhooks/.+")) { plugin.getLogger().warning("Invalid Discord webhook URL"); return; }
        JsonObject payload = new JsonObject();
        payload.addProperty("username", plugin.getConfig().getString("discord.username", "oblivion_bn"));
        String content = plugin.messages.plain(plugin.messages.render("discord-death", vars));
        payload.addProperty("content", content.substring(0, Math.min(1900, content.length())));
        JsonObject mentions = new JsonObject(); mentions.add("parse", new com.google.gson.JsonArray()); payload.add("allowed_mentions", mentions);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
            if (error != null) plugin.getLogger().warning("Discord webhook: " + error.getMessage());
            else if (response.statusCode() >= 300) plugin.getLogger().warning("Discord webhook HTTP " + response.statusCode());
        });
    }
            }
