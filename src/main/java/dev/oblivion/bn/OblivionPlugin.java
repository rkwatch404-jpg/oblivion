package dev.oblivion.bn;

import dev.oblivion.bn.storage.Store;
import dev.oblivion.bn.text.Messages;
import dev.oblivion.bn.identity.ProfileService;
import dev.oblivion.bn.identity.SkinService;
import dev.oblivion.bn.network.PacketService;
import dev.oblivion.bn.hardcore.LifeService;
import dev.oblivion.bn.cinema.CinemaService;
import dev.oblivion.bn.command.Commands;
import dev.oblivion.bn.integration.OblivionExpansion;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.util.logging.Level;

public final class OblivionPlugin extends JavaPlugin {
    public Store store;
    public Messages messages;
    public ProfileService profiles;
    public SkinService skins;
    public PacketService packets;
    public LifeService life;
    public CinemaService cinema;
    private OblivionExpansion expansion;
    private BukkitTask autosave;
    private volatile boolean stopping;

    @Override public void onEnable() {
        try {
            saveDefaultConfig();
            if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
            store = new Store(this);
            messages = new Messages(this);
            profiles = new ProfileService(this);
            skins = new SkinService(this);
            packets = new PacketService(this);
            life = new LifeService(this);
            cinema = new CinemaService(this);
            var manager = getServer().getPluginManager();
            manager.registerEvents(profiles, this);
            manager.registerEvents(packets, this);
            manager.registerEvents(life, this);
            manager.registerEvents(cinema, this);
            Commands executor = new Commands(this);
            for (String name : getDescription().getCommands().keySet()) {
                PluginCommand command = getCommand(name);
                if (command == null) throw new IllegalStateException("Missing command: " + name);
                command.setExecutor(executor);
                command.setTabCompleter(executor);
            }
            reloadSettings();
            if (manager.isPluginEnabled("PlaceholderAPI")) {
                expansion = new OblivionExpansion(this);
                expansion.register();
            }
            Bukkit.getOnlinePlayers().forEach(player -> {
                profiles.onConnect(player);
                cinema.onConnect(player);
                packets.sendCurrent(player);
            });
            getLogger().info("oblivion_bn enabled for Paper 1.21.11. PacketEvents is required.");
        } catch (Exception exception) {
            getLogger().log(Level.SEVERE, "Cannot enable oblivion_bn", exception);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    public boolean module(String name) { return getConfig().getBoolean("modules." + name, true); }

    public void reloadSettings() {
        reloadConfig();
        messages.reload();
        life.reload();
        packets.reload();
        profiles.reload();
        cinema.reload();
        if (autosave != null) autosave.cancel();
        long period = Math.max(5, getConfig().getLong("storage.autosave-seconds", 30)) * 20L;
        autosave = getServer().getScheduler().runTaskTimer(this, store::saveNow, period, period);
    }

    public void main(Runnable action) {
        if (stopping || !isEnabled()) return;
        if (Bukkit.isPrimaryThread()) action.run();
        else Bukkit.getScheduler().runTask(this, () -> { if (!stopping) action.run(); });
    }

    @Override public void onDisable() {
        stopping = true;
        if (autosave != null) autosave.cancel();
        if (expansion != null) expansion.unregister();
        if (packets != null) packets.close();
        if (cinema != null) cinema.close();
        if (profiles != null) profiles.restoreOnline();
        if (skins != null) skins.close();
        if (store != null) store.close();
    }
}
