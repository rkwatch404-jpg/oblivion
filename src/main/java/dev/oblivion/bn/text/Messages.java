package dev.oblivion.bn.text;

import dev.oblivion.bn.OblivionPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.util.*;

public final class Messages {
    private final OblivionPlugin plugin;
    private final MiniMessage mini = MiniMessage.miniMessage();
    private final LegacyComponentSerializer legacy = LegacyComponentSerializer.builder().character('&').hexColors().build();
    private volatile Map<String, String> values = Map.of();

    public Messages(OblivionPlugin plugin) { this.plugin = plugin; reload(); }

    public void reload() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "messages.yml"));
        Map<String, String> copy = new HashMap<>();
        for (String key : yaml.getKeys(true)) if (yaml.isString(key)) copy.put(key, yaml.getString(key, ""));
        values = Map.copyOf(copy);
    }

    public Component render(String key) { return render(key, Map.of()); }
    public Component render(String key, Map<String, String> vars) { return raw(values.getOrDefault(key, key), vars); }

    public Component raw(String text, Map<String, String> vars) {
        text = text.replace("\\n", "\n");
        Component component;
        if (text.startsWith("legacy:")) component = legacy.deserialize(text.substring(7));
        else if (text.startsWith("mm:")) component = mini.deserialize(text.substring(3));
        else if (text.matches("(?s).*<[a-zA-Z!/#].*")) component = mini.deserialize(text);
        else component = legacy.deserialize(text);
        for (var entry : vars.entrySet()) {
            component = component.replaceText(builder -> builder.matchLiteral("{" + entry.getKey() + "}").replacement(Component.text(entry.getValue())));
        }
        return component;
    }

    public void send(CommandSender sender, String key) { send(sender, key, Map.of()); }
    public void send(CommandSender sender, String key, Map<String, String> vars) { sender.sendMessage(render("prefix").append(render(key, vars))); }
    public String plain(Component component) { return PlainTextComponentSerializer.plainText().serialize(component); }
}
