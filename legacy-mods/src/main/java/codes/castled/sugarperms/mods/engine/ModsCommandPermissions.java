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

package codes.castled.sugarperms.mods.engine;

import codes.castled.sugarperms.ClaimPermissions;
import codes.castled.sugarperms.CommandPolicy;
import codes.castled.sugarperms.mods.EarlyCommand;
import codes.castled.sugarperms.mods.Game;
import codes.castled.sugarperms.mods.Hooks;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.locale.Message;
import net.luckperms.api.util.Tristate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * A permission for every command.
 *
 * <p>Commands of these versions only know operators and everyone else. The game asks each command if
 * the sender may use it, and a permission replaces the answer to that one question. It never makes
 * anyone an operator. If nobody has set the permission, the command decides as before.</p>
 */
public final class ModsCommandPermissions {
    private static final String EXAMPLE = String.join("\n",
            "# Every command has a permission: minecraft.command.<name>, or <mod id>.command.<name> for mods.",
            "# While it isn't set, the command stays with whoever could use it before, usually operators.",
            "# Set to true, it gives the command to players who are no operators. Set to false, it takes it",
            "# away from operators as well.",
            "synthetic-command-permissions=true",
            "",
            "# All commands. Without this line, only the ones named below.",
            "command.*=auto",
            "",
            "# Use your own permission for a command, or auto for the one above",
            "# command.home=mywarps.home",
            "");
    private static final String NONE = "";

    private final ModsPlugin plugin;
    private final Game game;
    private final CommandPolicy policy;
    private final Map<Object, String> permissions = Collections.synchronizedMap(new IdentityHashMap<>());
    private boolean discovered;

    ModsCommandPermissions(ModsPlugin plugin) throws IOException {
        this.plugin = plugin;
        this.game = plugin.getBootstrap().getGame();
        Path folder = plugin.getBootstrap().getDataDirectory();
        Files.createDirectories(folder);
        this.policy = new CommandPolicy(folder.resolve("commands.properties"), EXAMPLE, true);
    }

    /** @return null if the command should decide */
    Boolean canUse(Object command, Object source) {
        if (!this.plugin.getConfiguration().get(ConfigKeys.OPS_ENABLED)) {
            String name = this.game.commandName(command);
            if (name.equals("op") || name.equals("deop")) {
                return false;
            }
        }
        Object entity = this.game.playerBehind(source);
        ModsPlayer player = entity == null ? null : this.plugin.getBootstrap().getPlayer(entity);
        if (player == null) {
            return null; // the console, a command block or a mod
        }
        String permission = permission(command);
        Boolean answer = permission == null ? null : answer(player.check(permission));
        EarlyCommand original = answer == null && command instanceof EarlyCommand ? ((EarlyCommand) command).original() : null;
        return original == null ? answer : canUse(original, source); // a mod must not get around a denial by replacing the command
    }

    /** GriefPrevention3D still decides who owns a claim and what staff can do. This only takes commands away. */
    boolean forbidsClaim(Object entity, String[] args) {
        ModsPlayer player = this.plugin.getBootstrap().getPlayer(entity);
        try {
            if (player == null || player.check(ClaimPermissions.of(this.game.loader(), args)) != Tristate.FALSE) {
                return false;
            }
        } catch (ReflectiveOperationException e) {
            this.plugin.getLogger().severe("This version of GriefPrevention3D is unsupported, so nobody can use its commands", e);
        }
        Message.COMMAND_NO_PERMISSION.send(this.plugin.getSenderFactory().wrap(entity));
        return true;
    }

    static Boolean answer(Tristate value) {
        return value == Tristate.UNDEFINED ? null : (Boolean) value.asBoolean();
    }

    private String permission(Object command) {
        String permission = this.permissions.get(command);
        if (permission == null) {
            permission = find(command);
            this.permissions.put(command, permission);
        }
        return permission.equals(NONE) ? null : permission;
    }

    private String find(Object command) {
        String name = this.game.commandName(command);
        Object original = this.game.originalCommand(command);
        if (name == null || (this.plugin.getCommandManager() != null && this.plugin.getCommandManager().isOwn(original))) {
            return NONE;
        }
        name = clean(name);
        String permission = this.policy.permission(name, owner(original) + ".command." + name);
        return permission == null ? NONE : permission;
    }

    private static String owner(Object command) {
        if (command instanceof EarlyCommand && ((EarlyCommand) command).mod() != null) {
            return ((EarlyCommand) command).mod();
        }
        if (command instanceof EarlyCommand || command.getClass().getName().startsWith("net.minecraft.")) {
            return "minecraft";
        }
        String mod = Hooks.mods().owner(command);
        return mod == null ? "unknown" : clean(mod);
    }

    private static String clean(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
    }

    /** Once every mod has registered its commands, makes their permissions known to /lp and its editor. */
    void discover() {
        if (this.discovered) {
            return;
        }
        this.discovered = true;
        if (!this.policy.enabled()) {
            return;
        }
        Set<String> found = new TreeSet<>();
        Set<String> missing = new TreeSet<>(this.policy.declared());
        for (Object command : this.game.commands()) {
            String name = this.game.commandName(command);
            if (name != null) {
                missing.remove(clean(name));
            }
            String permission = permission(command);
            if (permission != null) {
                found.add(permission);
                this.plugin.getPermissionRegistry().insert(permission);
            }
        }
        this.plugin.getLogger().info("Found the permissions of " + found.size() + " commands.");
        if (!missing.isEmpty()) {
            this.plugin.getLogger().warn("Unsupported in commands.properties, because no mod registered them: " + String.join(", ", missing));
        }
    }
}
