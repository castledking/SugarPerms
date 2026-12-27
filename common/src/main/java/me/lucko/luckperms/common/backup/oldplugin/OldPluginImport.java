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

package me.lucko.luckperms.common.backup.oldplugin;

import com.google.common.collect.ImmutableSet;
import com.google.gson.JsonObject;
import me.lucko.luckperms.common.dependencies.Dependency;
import me.lucko.luckperms.common.locale.Message;
import me.lucko.luckperms.common.plugin.LuckPermsPlugin;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.storage.misc.DataConstraints;
import me.lucko.luckperms.common.util.Uuids;
import net.luckperms.api.context.DefaultContextKeys;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads the files of "Permissions" 2.x or GroupManager for {@code /lp import}. It never changes them. */
public final class OldPluginImport {
    /** Set to false for groups that may not place or break blocks. Permissions 2 enforced that on its own. */
    public static final String BUILD = "permissions.build";

    private static final String PERMISSIONS = "Permissions";
    private static final String GROUP_MANAGER = "GroupManager";

    private final LuckPermsPlugin plugin;
    private final boolean accounts;
    private final OldNotes notes = new OldNotes();
    /** The spelling of everyone who has played here, from the time when their files had the name. */
    private final Set<String> players;

    private OldPluginImport(LuckPermsPlugin plugin, boolean accounts, Path world) {
        this.plugin = plugin;
        this.accounts = accounts;
        this.players = playerFiles(world);
    }

    public static boolean isOldPlugin(String name) {
        return name.equalsIgnoreCase(PERMISSIONS) || name.equalsIgnoreCase(GROUP_MANAGER);
    }

    /**
     * Converts the files, and tells the sender what they should know about it.
     *
     * @param accounts if the names may stand for verified accounts, which the files can't prove
     * @return an export of LuckPerms, or null if there is nothing to import
     */
    public static JsonObject read(LuckPermsPlugin plugin, Sender sender, String name, boolean accounts) {
        name = name.equalsIgnoreCase(PERMISSIONS) ? PERMISSIONS : GROUP_MANAGER;
        Path data = plugin.getBootstrap().getDataDirectory().toAbsolutePath();
        List<Path> places = Stream.of(data.resolve(name), data.resolveSibling(name), Paths.get("plugins", name).toAbsolutePath())
                .distinct().collect(Collectors.toList());
        Path folder = places.stream().filter(Files::isDirectory).findFirst().orElse(null);
        if (folder == null) {
            say(sender, "There is no folder " + places.get(0) + (places.size() > 2 ? ", " : " or ") + places.stream().skip(1).map(Path::toString).collect(Collectors.joining(" or ")));
            return null;
        }

        try {
            loadYaml(plugin);
            String mainWorld = mainWorld();
            return new OldPluginImport(plugin, accounts, Paths.get(mainWorld)).read(sender, name.equals(PERMISSIONS) ? new OldPermissions() : new OldGroupManager(), folder, mainWorld);
        } catch (OldFilesException e) {
            say(sender, e.getMessage());
        } catch (Exception | LinkageError e) {
            plugin.getLogger().severe("Unable to import " + folder, e);
            say(sender, "Unable to import " + folder + ". The server log has the reason.");
        }
        return null;
    }

    private JsonObject read(Sender sender, OldPlugin old, Path folder, String mainWorld) throws OldFilesException {
        OldPlugin.Data files = old.read(folder, mainWorld, this.notes);
        Set<String> worlds = this.plugin.getContextManager().getPotentialContexts().getValues(DefaultContextKeys.WORLD_KEY);
        OldConverter converter = new OldConverter(old, files, mainWorld, worlds, this.notes);
        JsonObject export = converter.export(this::findPlayer);

        say(sender, "Found " + converter.groupCount() + " groups of " + old.name() + ", and " + converter.users().size() + " players with more than the default group. " +
                "Importing the groups and " + export.getAsJsonObject("users").entrySet().size() + " players.");
        this.notes.lines(!sender.isConsole()).forEach(line -> say(sender, line));
        if (!sender.isConsole() && this.notes.isLong()) {
            this.notes.lines(false).forEach(this.plugin.getLogger()::info);
            say(sender, "The server log has the full lists.");
        }
        return export;
    }

    private UUID findPlayer(String name) {
        if (!DataConstraints.PLAYER_USERNAME_TEST_LENIENT.test(name)) {
            this.notes.add("Left out, because players can't have these names", name);
            return null;
        }

        String spelling = name;
        if (!this.players.contains(name)) {
            List<String> similar = this.players.stream().filter(name::equalsIgnoreCase).collect(Collectors.toList());
            if (similar.size() > 1) {
                this.notes.add("Left out, because more than one player has this name with other capital letters", name);
                return null;
            }
            spelling = similar.isEmpty() ? name : similar.get(0);
        }

        // names are not in the database as they are spelled, so ask the server first if they are not accounts
        UUID known = this.plugin.getStorage().getPlayerUniqueId(spelling).join();
        UUID id = known != null && isAccount(known) ? known : this.plugin.getBootstrap().lookupUniqueId(spelling).orElse(known);
        if (id == null) {
            this.notes.add("Left out, because this server verifies accounts and doesn't know theirs yet. Import again when they have joined", name);
        } else if (isAccount(id) && !this.accounts) {
            this.notes.add("Left out, because an old file only has names and can't prove who owns the account today. Add --accounts to import these players too", name);
            return null;
        } else if (known == null && !this.players.contains(spelling)) {
            this.notes.add("Have not played here yet. They have to join with exactly these names, capital letters included", spelling);
        }
        return id;
    }

    /** Ids made from a name have version 3. */
    private static boolean isAccount(UUID id) {
        return id.version() == 4;
    }

    private Set<String> playerFiles(Path world) {
        try (Stream<Path> files = Files.list(world.resolve("players"))) {
            return files.map(x -> x.getFileName().toString()).filter(x -> x.endsWith(".dat"))
                    .map(x -> x.substring(0, x.length() - 4))
                    .map(x -> {
                        UUID id = Uuids.parse(x); // Poseidon has files with ids too
                        return id == null ? x : this.plugin.getBootstrap().lookupUsername(id).orElse(null);
                    })
                    .filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
        } catch (IOException e) {
            return Collections.emptySet(); // since 1.7.6 they are somewhere else
        }
    }

    private static String mainWorld() {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(Paths.get("server.properties"))) {
            properties.load(in);
        } catch (IOException e) {
            // not a server of the game
        }
        String name = properties.getProperty("level-name", "").trim();
        return name.isEmpty() ? "world" : name;
    }

    /** Bukkit has it, others only load it if something is stored as YAML. */
    private static void loadYaml(LuckPermsPlugin plugin) {
        try {
            org.yaml.snakeyaml.Yaml.class.getName();
        } catch (NoClassDefFoundError e) {
            plugin.getDependencyManager().loadDependencies(ImmutableSet.of(Dependency.SNAKEYAML));
        }
    }

    private static void say(Sender sender, String text) {
        Message.IMPORT_INFO.send(sender, text.endsWith(".") ? text.substring(0, text.length() - 1) : text); // it adds one
    }
}
