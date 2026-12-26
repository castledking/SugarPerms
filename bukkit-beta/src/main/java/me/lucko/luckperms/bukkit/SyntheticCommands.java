/*
 * This file is part of LuckPerms, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.luckperms.bukkit;

import codes.castled.sugarperms.CommandPolicy;
import me.lucko.luckperms.common.config.ConfigKeys;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.SimplePluginManager;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Gives plugin commands without a permission a node, if the owner asks for it.
 *
 * <p>Such a node can only take a command away. The command's own checks still run, so nobody gains
 * anything. All names of a command share one node.</p>
 */
final class SyntheticCommands {
    private static final String EXAMPLE = String.join("\n",
            "synthetic-command-permissions=false",
            "# Plugin commands which have no permission of their own. Use auto for <plugin>.command.<command>.",
            "# Everyone keeps access until a node is set to false.",
            "# command.home=auto",
            "# command.warp=mywarps.use",
            "# Every such command at once",
            "# command.*=auto",
            "");

    private final LPBukkitPlugin plugin;
    private final CommandPolicy policy;
    private final Map<PluginCommand, Guard> guards = new IdentityHashMap<>();
    private boolean reported;

    SyntheticCommands(LPBukkitPlugin plugin) throws IOException {
        this.plugin = plugin;
        Path folder = plugin.getBootstrap().getDataDirectory();
        Files.createDirectories(folder);
        this.policy = new CommandPolicy(folder.resolve("commands.properties"), EXAMPLE, true);
    }

    void register() {
        if (!this.policy.enabled()) {
            return;
        }
        // Plugins set their executors while they are being enabled, so wait for that to finish.
        BetaEvents events = this.plugin.getEvents();
        events.on(Event.Type.PLUGIN_ENABLE, Event.Priority.Monitor, PluginEnableEvent.class, e -> applySoon());
        events.on(Event.Type.PLUGIN_DISABLE, Event.Priority.Monitor, PluginDisableEvent.class, e -> remove(e.getPlugin()));
        applySoon();
    }

    private void applySoon() {
        this.plugin.getBootstrap().getScheduler().executeSync(this::apply);
    }

    private void apply() {
        if (this.plugin.getBootstrap().isServerStopping()) {
            return;
        }
        PluginManager manager = this.plugin.getBootstrap().getServer().getPluginManager();
        TreeSet<String> missing = new TreeSet<>(this.policy.declared());
        List<String> native_ = new ArrayList<>();

        for (Command registered : commands(manager)) {
            if (!(registered instanceof PluginCommand)) {
                continue;
            }
            PluginCommand command = (PluginCommand) registered;
            if (command.getPlugin() == this.plugin.getLoader()) {
                continue;
            }
            String name = command.getName().toLowerCase(Locale.ROOT);
            boolean declared = missing.remove(name);
            Guard guard = this.guards.get(command);
            if (guard != null) {
                guard.attach();
                continue;
            }
            String existing = command.getPermission();
            if (existing != null && !existing.isEmpty()) {
                if (declared) {
                    native_.add(name + " (" + existing + ")");
                }
                continue;
            }
            String node = this.policy.permission(name, automatic(command, name));
            if (node == null) {
                continue;
            }
            if (manager.getPermission(node) == null) {
                manager.addPermission(new Permission(node, "Use /" + name, PermissionDefault.TRUE));
            }
            guard = new Guard(command, node);
            this.guards.put(command, guard);
            guard.attach();
        }

        if (!this.reported) {
            this.reported = true;
            this.plugin.getLogger().info("Added permissions to " + this.guards.size() + " commands without one.");
            if (!native_.isEmpty()) {
                this.plugin.getLogger().warn("These commands in commands.properties keep the permission of their plugin: " + String.join(", ", native_));
            }
            if (!missing.isEmpty()) {
                this.plugin.getLogger().warn("Unsupported in commands.properties, because no plugin registered them: " + String.join(", ", missing));
            }
        }
    }

    private void remove(Plugin owner) {
        this.guards.values().removeIf(guard -> {
            if (guard.command.getPlugin() != owner) {
                return false;
            }
            guard.detach();
            return true;
        });
    }

    void unregister() {
        this.guards.values().forEach(Guard::detach);
        this.guards.clear();
    }

    private static String automatic(PluginCommand command, String name) {
        return clean(command.getPlugin().getDescription().getName()) + ".command." + clean(name);
    }

    private static String clean(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
    }

    private static List<Command> commands(PluginManager manager) {
        try {
            Field mapField = SimplePluginManager.class.getDeclaredField("commandMap");
            mapField.setAccessible(true);
            Field knownField = SimpleCommandMap.class.getDeclaredField("knownCommands");
            knownField.setAccessible(true);
            Map<?, ?> known = (Map<?, ?>) knownField.get(mapField.get(manager));
            List<Command> commands = new ArrayList<>();
            Map<Object, Boolean> seen = new IdentityHashMap<>();
            for (Object command : known.values()) {
                if (seen.put(command, true) == null) {
                    commands.add((Command) command);
                }
            }
            return commands;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to read the command list", e);
        }
    }

    private final class Guard implements CommandExecutor {
        private final PluginCommand command;
        private final String node;
        private CommandExecutor original;

        private Guard(PluginCommand command, String node) {
            this.command = command;
            this.node = node;
        }

        private void attach() {
            if (this.command.getExecutor() != this) {
                this.original = this.command.getExecutor();
                this.command.setExecutor(this);
            }
            // So that /help and SugarTab hide it too. Without the defaults, "not set" would count as denied.
            if (SyntheticCommands.this.plugin.getConfiguration().get(ConfigKeys.APPLY_BUKKIT_DEFAULT_PERMISSIONS)) {
                this.command.setPermission(this.node);
            }
        }

        private void detach() {
            if (this.command.getExecutor() == this) {
                this.command.setExecutor(this.original);
            }
            if (this.node.equals(this.command.getPermission())) {
                this.command.setPermission(null);
            }
        }

        @Override
        public boolean onCommand(org.bukkit.command.CommandSender sender, Command command, String label, String[] args) {
            // Poseidon 1 lets operators past the check in the command itself
            if (sender instanceof Player && sender.isPermissionSet(this.node) && !sender.hasPermission(this.node)) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to use this command.");
                return true;
            }
            return this.original.onCommand(sender, command, label, args);
        }
    }
}
