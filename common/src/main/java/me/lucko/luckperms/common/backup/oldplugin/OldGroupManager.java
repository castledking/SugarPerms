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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * GroupManager by gmcouto, as it came with Essentials for Beta. It has a folder for each world.
 *
 * <p>It asked the player first, then their group and what that inherits, then their subgroups, and the first list
 * with something about the permission decided. Within a list + won against -, and that against an ordinary entry.</p>
 */
final class OldGroupManager extends OldPlugin {
    private final Map<OldHolder, Set<OldHolder>> lineages = new IdentityHashMap<>();
    private final Map<OldHolder, Map<String, Integer>> marks = new IdentityHashMap<>();

    @Override
    String name() {
        return "GroupManager";
    }

    @Override
    Data read(Path folder, String mainWorld, OldNotes notes) throws OldFilesException {
        if (Files.exists(folder.resolve("globalgroups.yml"))) {
            throw new OldFilesException(folder + " is from a newer GroupManager, which has other rules. Only files of the one for Beta can be imported.");
        }

        Map<String, Path> folders = new TreeMap<>();
        if (Files.isDirectory(folder.resolve("worlds"))) {
            try (Stream<Path> found = Files.list(folder.resolve("worlds"))) {
                found.filter(Files::isDirectory).forEach(x -> folders.put(lower(x.getFileName().toString()), x));
            } catch (IOException e) {
                throw new OldFilesException("Unable to read " + folder + ": " + e.getMessage());
            }
        }

        OldWorld main;
        Path before = folder.resolve("data.yml"); // one file for everything, from the first versions
        String mainName = lower(mainWorld);
        if (!folders.containsKey(mainName) && Files.exists(before)) {
            main = readWorld(before, before, notes);
        } else {
            if (!folders.containsKey(mainName) && folders.size() == 1) {
                mainName = folders.keySet().iterator().next(); // from a server with another world
            }
            Path mainFolder = folders.remove(mainName);
            if (mainFolder == null) {
                throw new OldFilesException(folders.isEmpty() ? "There are no files of GroupManager in " + folder
                        : "The main world is called " + mainWorld + ", and " + folder.resolve("worlds") + " has no folder with that name. Rename the one that belongs to the main world.");
            }
            main = readWorld(mainFolder.resolve("groups.yml"), mainFolder.resolve("users.yml"), notes);
        }

        Data data = new Data(main);
        for (Map.Entry<String, Path> other : folders.entrySet()) {
            data.others.put(other.getKey(), readWorld(other.getValue().resolve("groups.yml"), other.getValue().resolve("users.yml"), notes));
        }
        readMirrors(folder.resolve("config.yml"), data, notes);
        return data;
    }

    /** Worlds that use the files of another one, even if they have their own. */
    private static void readMirrors(Path config, Data data, OldNotes notes) throws OldFilesException {
        if (!Files.exists(config)) {
            return;
        }
        Object value = OldYaml.read(config);
        for (String key : new String[]{"settings", "permission", "world", "mirror"}) {
            value = OldYaml.map(value).get(key);
        }
        Map<String, OldWorld> own = new LinkedHashMap<>(data.others);
        for (Map.Entry<String, Object> mirror : OldYaml.map(value).entrySet()) {
            if (mirror.getValue() instanceof Map) {
                notes.add("Mirrors of only the groups or players of a world can't be imported", mirror.getKey());
                continue;
            }
            OldWorld source = own.get(lower(mirror.getKey()));
            for (String world : listOrOne(mirror.getValue())) {
                if (source != null) {
                    data.others.put(lower(world), source);
                } else {
                    data.others.remove(lower(world));
                }
            }
        }
    }

    private static OldWorld readWorld(Path groupsFile, Path usersFile, OldNotes notes) throws OldFilesException {
        OldWorld world = new OldWorld();
        Map<String, Object> groups = OldYaml.map(OldYaml.read(groupsFile).get("groups"));
        for (Map.Entry<String, Object> entry : groups.entrySet()) {
            if (entry.getKey().startsWith("g:")) {
                throw new OldFilesException(groupsFile + " is from a newer GroupManager, which has other rules. Only files of the one for Beta can be imported.");
            }
            Map<String, Object> group = OldYaml.map(entry.getValue());
            OldHolder holder = holder(world.groups, entry.getKey(), notes);
            readHolder(holder, group);
            // every group has these, so they are never inherited
            holder.info.putIfAbsent("prefix", "");
            holder.info.putIfAbsent("suffix", "");
            holder.info.putIfAbsent("build", "false");
            if (isTrue(group.get("default"))) {
                world.defaultGroup = lower(entry.getKey()); // the last one
            }
        }
        if (world.defaultGroup == null) {
            throw new OldFilesException(groupsFile + " has no default group. GroupManager needs one too.");
        }
        groups.forEach((name, value) -> addGroups(world, world.groups.get(lower(name)), OldYaml.list(OldYaml.map(value).get("inheritance")), notes));

        OldYaml.map(OldYaml.read(usersFile).get("users")).forEach((name, value) -> {
            Map<String, Object> user = OldYaml.map(value);
            OldHolder holder = holder(world.users, name, notes);
            readHolder(holder, user);
            String group = OldYaml.text(user.get("group"));
            addGroups(world, holder, Collections.singletonList(group.isEmpty() ? world.defaultGroup : group), notes);
            if (holder.groups.isEmpty()) {
                holder.groups.add(world.defaultGroup);
            }
            // it never took the default group as a subgroup
            addGroups(world, holder, listOrOne(user.get("subgroups")).stream()
                    .filter(x -> !lower(x).equals(world.defaultGroup)).collect(Collectors.toList()), notes);
        });
        return world;
    }

    private static void readHolder(OldHolder holder, Map<String, Object> values) {
        holder.permissions.addAll(listOrOne(values.get("permissions")));
        readInfo(holder, "", values.get("info"));
    }

    /** The entry without its mark in lower case, and only a * from the first level that has one. */
    private static String permission(String entry) {
        StringBuilder permission = new StringBuilder();
        for (String level : (entry.startsWith("+") || entry.startsWith("-") ? entry.substring(1) : entry).split("\\.")) {
            if (level.isEmpty()) {
                continue;
            }
            permission.append(permission.length() == 0 ? "" : ".");
            if (level.contains("*")) {
                return permission.append("*").toString();
            }
            permission.append(lower(level));
        }
        return permission.toString();
    }

    @Override
    Map<String, String> translate(OldHolder holder, String entry, OldNotes notes) {
        String permission = permission(entry);
        if (permission.isEmpty()) {
            return Collections.emptyMap();
        }
        if (permission.endsWith("*") && !lower(entry).endsWith(permission)) {
            notes.add("GroupManager read a level with a * as everything below the one before, and so does this import", entry + " of " + holder.name);
        }
        return Collections.singletonMap(permission, permission.replace("*", ANY));
    }

    /** What the lists of a holder say for a permission or wildcard: 1 for an ordinary entry, 2 for - and 3 for +. */
    private static Map<String, Integer> marks(OldHolder holder) {
        Map<String, Integer> marks = new HashMap<>();
        for (String entry : holder.permissions) {
            marks.merge(permission(entry), entry.startsWith("+") ? 3 : entry.startsWith("-") ? 2 : 1, Math::max);
        }
        return marks;
    }

    @Override
    Boolean decide(OldWorld world, OldHolder holder, String permission) {
        String asked = permission(permission);
        for (OldHolder next : this.lineages.computeIfAbsent(holder, k -> lineage(world, k, true))) {
            Map<String, Integer> marks = this.marks.computeIfAbsent(next, OldGroupManager::marks);
            int mark = Math.max(marks.getOrDefault(asked, 0), marks.getOrDefault("*", 0));
            for (int dot = asked.indexOf('.'); dot != -1; dot = asked.indexOf('.', dot + 1)) {
                mark = Math.max(mark, marks.getOrDefault(asked.substring(0, dot) + ".*", 0));
            }
            if (mark != 0) {
                return mark != 2;
            }
        }
        return null;
    }

    /** Subgroups don't count here. */
    @Override
    String info(OldWorld world, OldHolder holder, String key) {
        OldHolder group = holder;
        if (world.groups.get(lower(holder.name)) != holder) {
            if (holder.info.containsKey(key)) {
                return holder.info.get(key);
            }
            group = world.groups.get(holder.groups.get(0));
        }
        for (OldHolder next : lineage(world, group, true)) {
            if (next.info.containsKey(key)) {
                return next.info.get(key);
            }
        }
        return "";
    }
}
