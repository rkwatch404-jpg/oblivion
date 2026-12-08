package dev.oblivion.bn.integration;

import dev.oblivion.bn.OblivionPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import java.util.Locale;

public final class OblivionExpansion extends PlaceholderExpansion {
    private final OblivionPlugin plugin;
    public OblivionExpansion(OblivionPlugin plugin) { this.plugin = plugin; }
    @Override public @NotNull String getIdentifier() { return "oblivion"; }
    @Override public @NotNull String getAuthor() { return "Oblivion"; }
    @Override public @NotNull String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }

    @Override public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        String key = params.toLowerCase(Locale.ROOT);
        if (key.equals("alive")) return String.valueOf(plugin.store.aliveCount());
        if (key.equals("banned")) return String.valueOf(plugin.store.bannedCount());
        if (player == null) return "";
        var view = plugin.store.view(player.getUniqueId());
        if (key.equals("nick")) return view == null ? "" : view.nick().isBlank() ? view.name() : view.nick();
        if (key.equals("immortal")) return String.valueOf(plugin.life.immortal(player.getUniqueId()));
        return null;
    }
}
