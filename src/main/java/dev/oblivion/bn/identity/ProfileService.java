package dev.oblivion.bn.identity;

import dev.oblivion.bn.OblivionPlugin;
import dev.oblivion.bn.storage.Store;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import java.util.*;

public final class ProfileService implements Listener {
    private final OblivionPlugin plugin;
    private volatile boolean renderChat;

    public ProfileService(OblivionPlugin plugin) { this.plugin = plugin; }

    public void reload() {
        renderChat = plugin.module("identity") && plugin.getConfig().getBoolean("identity.chat-renderer", true);
        Bukkit.getOnlinePlayers().forEach(this::apply);
    }

    public void onConnect(Player player) {
        UUID id = player.getUniqueId();
        String path = plugin.store.path(id);
        if (!plugin.store.data.contains(path + ".name")) {
            plugin.store.data.set(path + ".name", player.getName());
            captureTexture(player);
        }
        plugin.store.changed();
        apply(player);
    }

    private void captureTexture(Player player) {
        String path = plugin.store.path(player.getUniqueId()) + ".original";
        plugin.store.data.set(path + ".value", null);
        plugin.store.data.set(path + ".signature", null);
        for (ProfileProperty property : player.getPlayerProfile().getProperties()) {
            if (property.getName().equals("textures")) {
                plugin.store.data.set(path + ".value", property.getValue());
                plugin.store.data.set(path + ".signature", property.getSignature());
                break;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.store.data.set(plugin.store.path(player.getUniqueId()) + ".name", player.getName());
        captureTexture(player);
        onConnect(player);
        if (plugin.module("identity") && plugin.getConfig().getBoolean("skins.auto-apply") && !plugin.store.data.contains(plugin.store.path(player.getUniqueId()) + ".skin.value")) {
            List<String> pool = plugin.getConfig().getStringList("skins.pool");
            if (!pool.isEmpty()) plugin.skins.apply(player, pool.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(pool.size())), Bukkit.getConsoleSender());
        }
    }

    public String original(UUID id) {
        Store.View view = plugin.store.view(id);
        return view == null ? id.toString() : view.name();
    }

    public String display(UUID id) {
        Store.View view = plugin.store.view(id);
        if (view == null) return id.toString();
        return plugin.module("identity") && !view.nick().isBlank() ? view.nick() : view.name();
    }

    public Player resolve(String input) {
        UUID id = plugin.store.find(input);
        if (id != null) return Bukkit.getPlayer(id);
        for (Player player : Bukkit.getOnlinePlayers()) if (player.getName().equalsIgnoreCase(input)) return player;
        return null;
    }

    public Set<String> reserved(UUID except) {
        Set<String> reserved = new HashSet<>();
        for (var entry : plugin.store.views().entrySet()) {
            if (entry.getKey().equals(except)) continue;
            reserved.add(entry.getValue().name().toLowerCase(Locale.ROOT));
            String nick = entry.getValue().nick();
            if (!nick.isBlank()) {
                reserved.add(nick.toLowerCase(Locale.ROOT));
                reserved.add(nick.substring(0, Math.min(16, nick.length())).toLowerCase(Locale.ROOT));
            }
        }
        return reserved;
    }

    public void setNick(UUID id, String nick) {
        int limit = plugin.getConfig().getBoolean("identity.allow-display-overflow") ? Math.min(64, Math.max(16, plugin.getConfig().getInt("identity.max-display-length", 64))) : 16;
        if (!nick.isEmpty()) {
            if (!nick.matches("[A-Za-z0-9_]{1," + limit + "}")) throw new IllegalArgumentException("Nickname must match [A-Za-z0-9_] and length <= " + limit);
            Set<String> used = reserved(id);
            String profileName = nick.substring(0, Math.min(16, nick.length())).toLowerCase(Locale.ROOT);
            if (used.contains(nick.toLowerCase(Locale.ROOT)) || used.contains(profileName)) throw new IllegalArgumentException("Nickname is reserved by another player");
        }
        plugin.store.data.set(plugin.store.path(id) + ".nick", nick.isEmpty() ? null : nick);
        plugin.store.changed();
        Player online = Bukkit.getPlayer(id);
        if (online != null) apply(online);
    }

    public void apply(Player player) { apply(player, plugin.module("identity")); }

    private void apply(Player player, boolean custom) {
        UUID id = player.getUniqueId();
        String path = plugin.store.path(id);
        String original = plugin.store.data.getString(path + ".name", player.getName());
        String nick = custom ? plugin.store.data.getString(path + ".nick", "") : "";
        String shown = nick.isBlank() ? original : nick;
        PlayerProfile profile = Bukkit.createProfile(id, shown.substring(0, Math.min(16, shown.length())));
        String skinPath = custom && plugin.store.data.contains(path + ".skin.value") ? path + ".skin" : path + ".original";
        String value = plugin.store.data.getString(skinPath + ".value", "");
        if (!value.isBlank()) profile.setProperty(new ProfileProperty("textures", value, plugin.store.data.getString(skinPath + ".signature")));
        player.setPlayerProfile(profile);
        player.displayName(Component.text(shown));
        player.playerListName(Component.text(shown));
    }

    public void resetSkin(Player player) {
        plugin.skins.invalidate(player.getUniqueId());
        plugin.store.data.set(plugin.store.path(player.getUniqueId()) + ".skin", null);
        plugin.store.changed();
        apply(player);
    }

    public void restoreOnline() {
        if (plugin.getConfig().getBoolean("skins.restore-on-disable", true)) Bukkit.getOnlinePlayers().forEach(player -> apply(player, false));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void chat(AsyncChatEvent event) {
        if (!renderChat) return;
        event.renderer((source, displayName, message, viewer) -> Component.text("<").append(displayName).append(Component.text("> ")).append(message));
    }
}
