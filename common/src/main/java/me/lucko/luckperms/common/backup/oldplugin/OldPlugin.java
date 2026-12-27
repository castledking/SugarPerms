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

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A plugin from before Bukkit had permissions: how to read its files, and what it answered. */
abstract class OldPlugin {
    /** Stands for any permission below a wildcard. No plugin asks for this one. */
    static final String ANY = "~";

    /** The rules of the main world, and those of all worlds that have others, by world name in lower case. */
    static final class Data {
        final OldWorld main;
        final Map<String, OldWorld> others = new LinkedHashMap<>();

        Data(OldWorld main) {
            this.main = main;
        }
    }

    abstract String name();

    /**
     * Reads the files.
     *
     * @param mainWorld the name of the main world. Its rules are also those of every world without its own.
     */
    abstract Data read(Path folder, String mainWorld, OldNotes notes) throws OldFilesException;

    /**
     * Translates one entry of a permission list.
     *
     * @return the permissions that depend on it, each with the question to {@link #decide} it by
     */
    abstract Map<String, String> translate(OldHolder holder, String entry, OldNotes notes);

    /**
     * What the plugin answered.
     *
     * @return null if nothing in the files says something about it
     */
    abstract Boolean decide(OldWorld world, OldHolder holder, String permission);

    /** The value of a prefix, suffix or something else. Empty if there is none. */
    abstract String info(OldWorld world, OldHolder holder, String key);

    /** Permissions with the same answer for a whole group, no matter what the lists say. */
    Map<String, Boolean> fixed(OldWorld world, OldHolder group, OldNotes notes) {
        return Collections.emptyMap();
    }

    static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    static OldHolder holder(Map<String, OldHolder> all, String name, OldNotes notes) {
        OldHolder holder = new OldHolder(name);
        if (all.put(lower(name), holder) != null) {
            notes.add("Listed more than once, only the last entry counts", name);
        }
        return holder;
    }

    static void readInfo(OldHolder holder, String path, Object value) {
        if (value instanceof Map) {
            OldYaml.map(value).forEach((key, inner) -> readInfo(holder, path.isEmpty() ? key : path + "." + key, inner));
        } else if (value != null && !path.isEmpty()) {
            holder.info.put(path, value.toString());
        }
    }

    /** Adds groups that exist. */
    static void addGroups(OldWorld world, OldHolder holder, Collection<String> groups, OldNotes notes) {
        for (String group : groups) {
            String name = lower(group);
            if (!world.groups.containsKey(name)) {
                notes.add("Groups that are not in the files", group + " of " + holder.name);
            } else if (!holder.groups.contains(name)) {
                holder.groups.add(name);
            }
        }
    }

    /**
     * Everything a holder gets something from, themselves first.
     *
     * @param lastFirst whether a group looks at the last of its parents first
     */
    static Set<OldHolder> lineage(OldWorld world, OldHolder holder, boolean lastFirst) {
        Set<OldHolder> seen = new LinkedHashSet<>();
        Set<String> known = new LinkedHashSet<>();
        seen.add(holder);
        boolean group = world.groups.get(lower(holder.name)) == holder;
        for (String start : group ? Collections.singletonList(lower(holder.name)) : holder.groups) {
            if (!group) {
                known.clear(); // each group of a player is searched on its own
            }
            Deque<String> stack = new ArrayDeque<>();
            stack.push(start);
            known.add(start);
            while (!stack.isEmpty()) {
                OldHolder next = world.groups.get(lastFirst ? stack.pop() : stack.pollLast());
                seen.add(next);
                for (String parent : next.groups) {
                    if (known.add(parent)) {
                        stack.push(parent);
                    }
                }
            }
        }
        return seen;
    }

    static boolean isTrue(Object value) {
        return "true".equalsIgnoreCase(OldYaml.text(value));
    }

    static List<String> listOrOne(Object value) {
        return value instanceof String ? Collections.singletonList((String) value) : OldYaml.list(value);
    }
}
