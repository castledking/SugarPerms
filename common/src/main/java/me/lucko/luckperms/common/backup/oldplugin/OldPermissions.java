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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * "Permissions" 2.x by Nijikokun and TheYeti, with the rules of 2.7.4. It has one file for each world.
 *
 * <p>It threw the lists of a player and all their groups together. A denial won against everything, but it had to
 * name the exact permission.</p>
 */
final class OldPermissions extends OldPlugin {
    private static final String BUILD_NOTE = "These groups may not place or break blocks. SugarPerms enforces it on Beta Bukkit servers " +
            "with " + OldPluginImport.BUILD + "=false, others need a protection plugin";

    private static final String[][] COLORS = {
            {"black", "0"}, {"navy", "1"}, {"green", "2"}, {"teal", "3"}, {"red", "4"}, {"purple", "5"}, {"gold", "6"}, {"silver", "7"},
            {"gray", "8"}, {"blue", "9"}, {"lime", "a"}, {"aqua", "b"}, {"rose", "c"}, {"pink", "d"}, {"yellow", "e"}, {"white", "f"}
    };

    private final Map<OldHolder, Set<String>> all = new IdentityHashMap<>();
    /** Groups with a parent that is not in the files. */
    private final Set<OldHolder> withoutParent = Collections.newSetFromMap(new IdentityHashMap<>());

    @Override
    String name() {
        return "Permissions 2";
    }

    @Override
    Data read(Path folder, String mainWorld, OldNotes notes) throws OldFilesException {
        Map<String, Path> files;
        try (Stream<Path> found = Files.list(folder)) {
            List<Path> list = found.collect(Collectors.toList());
            for (Path file : list) {
                if (Files.exists(file.resolve("groups.yml")) || Files.exists(file.resolve("users.yml"))) {
                    throw new OldFilesException(file + " is from Permissions 3, which had other rules. Only files of Permissions 2 can be imported.");
                }
            }
            files = list.stream().filter(x -> x.getFileName().toString().endsWith(".yml"))
                    .collect(Collectors.toMap(x -> x.getFileName().toString().replaceFirst("\\.yml$", ""), x -> x, (a, b) -> a, TreeMap::new));
        } catch (IOException e) {
            throw new OldFilesException("Unable to read " + folder + ": " + e.getMessage());
        }

        // it looked for these when it started
        String main = Stream.of(mainWorld, "world", "config").filter(files::containsKey).findFirst().orElse(null);
        files.remove("config".equals(main) ? "" : "config");
        if (main == null && files.size() == 1) {
            main = files.keySet().iterator().next(); // from a server with another world
        }
        if (main == null) {
            throw new OldFilesException(files.isEmpty() ? "There are no files of Permissions 2 in " + folder
                    : "The main world is called " + mainWorld + ", and " + folder + " has no " + mainWorld + ".yml. Rename the file that belongs to the main world.");
        }

        Map<String, OldWorld> worlds = new LinkedHashMap<>();
        Map<String, String> copies = new LinkedHashMap<>();
        for (Map.Entry<String, Path> file : files.entrySet()) {
            String name = file.getKey();
            if (!name.equals(main) && !Files.exists(folder.resolve(lower(name) + ".yml"))) {
                notes.add("Left out, because Permissions only read files with names in lower case", name + ".yml");
                continue;
            }
            Map<String, Object> root = OldYaml.read(file.getValue());
            String copied = OldYaml.text(OldYaml.map(OldYaml.map(root.get("plugin")).get("permissions")).get("copies"));
            if (!name.equals(main) && !copied.isEmpty()) {
                copies.put(name, copied);
            } else {
                worlds.put(name, readWorld(root, notes));
            }
        }

        Data data = new Data(worlds.remove(main));
        data.others.putAll(worlds);
        copies.forEach((name, copied) -> {
            for (int i = 0; i < copies.size() && copies.containsKey(copied); i++) {
                copied = copies.get(copied);
            }
            if (worlds.containsKey(copied)) {
                data.others.put(name, worlds.get(copied));
            } // otherwise it is like the main world
        });
        return data;
    }

    private OldWorld readWorld(Map<String, Object> root, OldNotes notes) {
        OldWorld world = new OldWorld();
        Map<String, Object> groups = OldYaml.map(root.get("groups"));
        groups.forEach((name, value) -> {
            Map<String, Object> group = OldYaml.map(value);
            readHolder(holder(world.groups, name, notes), group);
            if (world.defaultGroup == null && isTrue(group.get("default"))) {
                world.defaultGroup = lower(name);
            }
        });
        groups.forEach((name, value) -> {
            OldHolder group = world.groups.get(lower(name));
            List<String> parents = OldYaml.list(OldYaml.map(value).get("inheritance"));
            addGroups(world, group, parents, notes);
            if (!parents.stream().allMatch(x -> world.groups.containsKey(lower(x)))) {
                this.withoutParent.add(group);
            }
        });

        OldYaml.map(root.get("users")).forEach((name, value) -> {
            Map<String, Object> user = OldYaml.map(value);
            OldHolder holder = holder(world.users, name, notes);
            readHolder(holder, user);
            String group = OldYaml.text(user.get("group"));
            if (!group.isEmpty()) {
                addGroups(world, holder, Collections.singletonList(group), notes);
            }
            if (holder.groups.isEmpty() && world.defaultGroup != null) {
                holder.groups.add(world.defaultGroup);
            }
        });
        return world;
    }

    private static void readHolder(OldHolder holder, Map<String, Object> values) {
        holder.permissions.addAll(OldYaml.list(values.get("permissions")));
        readInfo(holder, "", values.get("info"));
        for (String key : new String[]{"prefix", "suffix"}) {
            holder.info.computeIfPresent(key, (k, text) -> {
                for (String[] color : COLORS) {
                    text = text.replace("<" + color[0] + ">", "&" + color[1]);
                }
                return text;
            });
        }
    }

    @Override
    Map<String, String> translate(OldHolder holder, String entry, OldNotes notes) {
        if (entry.startsWith("-")) {
            String denied = entry.substring(1);
            if (denied.equals("*") || denied.endsWith(".*")) {
                notes.add("Left out, because Permissions 2 ignored denials with a *", entry + " of " + holder.name);
                return Collections.emptyMap();
            }
            return Collections.singletonMap(lower(denied), denied);
        }
        if (entry.equals("*")) {
            return Collections.singletonMap(entry, ANY);
        }
        if (!entry.endsWith(".*")) {
            return Collections.singletonMap(lower(entry), entry);
        }
        Map<String, String> permissions = new LinkedHashMap<>();
        String parent = entry.substring(0, entry.length() - 2);
        permissions.put(lower(entry), parent + "." + ANY);
        if (parent.contains(".")) {
            permissions.put(lower(parent), parent); // a.b.* was good for a.b too, but a.* not for a
        }
        return permissions;
    }

    @Override
    Boolean decide(OldWorld world, OldHolder holder, String permission) {
        Set<String> all = this.all.computeIfAbsent(holder, k -> lineage(world, holder, false).stream()
                .flatMap(x -> x.permissions.stream()).collect(Collectors.toCollection(HashSet::new)));
        if (all.contains("-" + permission)) {
            return false;
        }
        if (all.contains("*") || all.contains(permission)) {
            return true;
        }
        if (permission.contains(".")) {
            for (int dot = permission.indexOf('.'); dot != -1; dot = permission.indexOf('.', dot + 1)) {
                if (all.contains(permission.substring(0, dot) + ".*")) {
                    return true;
                }
            }
            if (all.contains(permission + ".*")) {
                return true;
            }
        }
        return null;
    }

    /** Groups don't inherit these. Who may build is said for every group, and not saying it meant no. */
    @Override
    String info(OldWorld world, OldHolder holder, String key) {
        String own = holder.info.getOrDefault(key, "");
        boolean group = world.groups.get(lower(holder.name)) == holder;
        if (group && key.equals("build")) {
            return String.valueOf(isTrue(own));
        }
        return own.isEmpty() && !group && !holder.groups.isEmpty() ? info(world, world.groups.get(holder.groups.get(0)), key) : own;
    }

    /** It also protected all blocks from groups that may not build, and whose parents may not either. */
    @Override
    Map<String, Boolean> fixed(OldWorld world, OldHolder group, OldNotes notes) {
        if (world.groups.values().stream().allMatch(x -> canBuild(world, x))) {
            return Collections.emptyMap();
        }
        if (!canBuild(world, group)) {
            notes.add(BUILD_NOTE, group.name);
        }
        return Collections.singletonMap(OldPluginImport.BUILD, canBuild(world, group));
    }

    private boolean canBuild(OldWorld world, OldHolder group) {
        return isTrue(group.info.get("build")) || group.groups.stream().anyMatch(x -> isTrue(world.groups.get(x).info.get("build")))
                || (this.withoutParent.contains(group) && world.defaultGroup != null && isTrue(world.groups.get(world.defaultGroup).info.get("build"))); // instead of the missing one
    }
}
