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

import com.google.gson.JsonObject;
import me.lucko.luckperms.common.model.manager.group.GroupManager;
import me.lucko.luckperms.common.node.AbstractNode;
import me.lucko.luckperms.common.node.factory.NodeBuilders;
import me.lucko.luckperms.common.node.types.DisplayName;
import me.lucko.luckperms.common.node.types.Inheritance;
import me.lucko.luckperms.common.node.types.Meta;
import me.lucko.luckperms.common.node.types.Prefix;
import me.lucko.luckperms.common.node.types.Suffix;
import me.lucko.luckperms.common.node.types.Weight;
import me.lucko.luckperms.common.node.utils.NodeJsonSerializer;
import me.lucko.luckperms.common.storage.misc.DataConstraints;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;

/** Turns the data of an old plugin into an export of LuckPerms. */
final class OldConverter {
    /** The old plugins had no priorities. If all are the same, the closest one counts, as it did there. */
    private static final int PRIORITY = 100;
    /** Everyone needs a group that counts in all worlds, or LuckPerms adds the default one. */
    private static final String PER_WORLD = "per-world";

    private final OldPlugin plugin;
    private final OldNotes notes;
    private final List<Rules> all = new ArrayList<>();

    private final Map<String, Nodes> groups = new TreeMap<>();
    private final Map<String, Nodes> users = new TreeMap<>();
    /** Users by name in lower case, and their main group. */
    private final Map<String, String> mainGroups = new HashMap<>();
    private final Map<String, String> spelling = new HashMap<>();

    /** The same rules, and all worlds that have them. */
    private final class Rules {
        final OldWorld data;
        final Set<String> worlds = new TreeSet<>();
        final Answers<Boolean> permissions;
        final Answers<String> info;
        /** What to ask the old plugin about a permission. More than one if it cared about capital letters. */
        private final Map<String, Set<String>> questions = new HashMap<>();
        private final Map<String, Map<String, Boolean>> fixed = new HashMap<>();
        private final Map<String, Set<String>> userLists = new HashMap<>();

        Rules(OldWorld data) {
            this.data = data;
            Map<String, Set<String>> lists = new HashMap<>();
            data.groups.forEach((name, group) -> {
                lists.put(name, translate(group));
                this.fixed.put(name, OldConverter.this.plugin.fixed(data, group, OldConverter.this.notes));
            });
            data.users.forEach((name, user) -> this.userLists.put(name, translate(user)));
            this.permissions = new Answers<>(data.groups, lists, null, this::decide);

            Map<String, Set<String>> info = new HashMap<>();
            data.groups.forEach((name, group) -> {
                Set<String> keys = new LinkedHashSet<>(group.info.keySet());
                keys.add("build"); // has a value for every group, also if the file has none
                info.put(name, keys);
            });
            this.info = new Answers<>(data.groups, info, "", (holder, key) -> OldConverter.this.plugin.info(data, holder, key));
        }

        private Set<String> translate(OldHolder holder) {
            Set<String> permissions = new LinkedHashSet<>();
            for (String entry : holder.permissions) {
                OldConverter.this.plugin.translate(holder, entry, OldConverter.this.notes).forEach((permission, question) -> {
                    if (isUsable(permission, holder)) {
                        permissions.add(permission);
                        this.questions.computeIfAbsent(permission, k -> new HashSet<>()).add(question);
                    }
                });
            }
            return permissions;
        }

        private Boolean decide(OldHolder holder, String permission) {
            Boolean answer = null;
            for (String question : this.questions.get(permission)) {
                Boolean next = OldConverter.this.plugin.decide(this.data, holder, question);
                if (next != null && !Boolean.FALSE.equals(answer)) {
                    answer = next;
                }
            }
            return answer;
        }

        Map<String, Boolean> ofGroup(String name) {
            Map<String, Boolean> permissions = new LinkedHashMap<>(this.permissions.group(name));
            permissions.putAll(this.fixed.get(name));
            return permissions;
        }

        /** LuckPerms has names without spaces, and always uses the group "default" for everyone without one. */
        String rename(String group) {
            if (group.equals(GroupManager.DEFAULT_GROUP_NAME) && !group.equals(this.data.defaultGroup)) {
                return "old-default";
            }
            return group.replace(' ', '_');
        }
    }

    /** What a group or player gets, and in which of {@link #all} they do. */
    private final class Nodes {
        private final Map<Node, Set<Rules>> nodes = new LinkedHashMap<>();
        private final List<Node> always = new ArrayList<>();

        void add(Rules rules, Node node) {
            this.nodes.computeIfAbsent(node, k -> new HashSet<>()).add(rules);
        }

        void add(Rules rules, Map<String, Boolean> permissions, Map<String, String> info) {
            permissions.forEach((permission, value) -> add(rules, NodeBuilders.determineMostApplicable(permission).value(value).build()));
            info.forEach((key, value) -> {
                Node node = key.equals("prefix") ? Prefix.builder(value, PRIORITY).build()
                        : key.equals("suffix") ? Suffix.builder(value, PRIORITY).build() : Meta.builder(key, value).build();
                if (DataConstraints.PERMISSION_TEST.test(node.getKey())) {
                    add(rules, node);
                } else {
                    OldConverter.this.notes.add("Left out, because it is too long", key);
                }
            });
        }

        boolean isEverywhere(Set<Rules> in) {
            return in.size() == OldConverter.this.all.size();
        }

        boolean hasGroupEverywhere() {
            return this.nodes.entrySet().stream().anyMatch(x -> x.getKey() instanceof Inheritance && isEverywhere(x.getValue()));
        }

        JsonObject toJson() {
            List<Node> result = new ArrayList<>(this.always);
            this.nodes.forEach((node, in) -> {
                if (isEverywhere(in)) {
                    result.add(node);
                } else {
                    in.stream().flatMap(x -> x.worlds.stream()).sorted()
                            .forEach(world -> result.add(node.toBuilder().withContext(DefaultContextKeys.WORLD_KEY, world).build()));
                }
            });
            JsonObject json = new JsonObject();
            json.add("nodes", NodeJsonSerializer.serializeNodes(result));
            return json;
        }
    }

    /**
     * Converts everything except for the ids of players.
     *
     * @param mainWorld the main world of this server
     * @param serverWorlds all worlds this server has right now, in lower case
     */
    OldConverter(OldPlugin plugin, OldPlugin.Data data, String mainWorld, Collection<String> serverWorlds, OldNotes notes) throws OldFilesException {
        this.plugin = plugin;
        this.notes = notes;

        Map<OldWorld, Rules> known = new LinkedHashMap<>();
        Rules main = known.computeIfAbsent(data.main, Rules::new);
        data.others.forEach((name, world) -> known.computeIfAbsent(world, Rules::new).worlds.add(name));
        this.all.addAll(known.values());
        main.worlds.add(OldPlugin.lower(mainWorld));
        main.worlds.addAll(serverWorlds);
        this.all.stream().skip(1).forEach(x -> main.worlds.removeAll(x.worlds));
        if (this.all.size() > 1) {
            data.others.keySet().stream().sorted().forEach(name -> {
                notes.add("Worlds with their own rules. A world that is added later only gets what is the same in all of them", name);
                if (!serverWorlds.isEmpty() && !serverWorlds.contains(name)) {
                    notes.add("This server has no worlds with these names, so what belongs to them does nothing yet", name);
                }
            });
        }

        for (Rules rules : this.all) {
            for (String group : rules.data.groups.keySet()) {
                if (!rules.rename(group).equals(group) && rules.data.groups.containsKey(rules.rename(group))) {
                    throw new OldFilesException("The group \"" + group + "\" would become " + rules.rename(group) + ", but there already is one with that name. Rename one of them.");
                }
            }
        }
        this.all.forEach(this::addGroups);
        this.all.forEach(this::addUsers);
        this.users.keySet().removeIf(this::isLikeUnlisted); // nobody has to be listed for being in the default group
        addWeights();
        for (Nodes user : this.users.values()) {
            if (this.all.size() > 1 && !user.hasGroupEverywhere()) {
                this.groups.computeIfAbsent(PER_WORLD, k -> new Nodes());
                user.always.add(Inheritance.builder(PER_WORLD).build());
                notes.add("A new group without permissions, for players with other groups in each world. Without it, LuckPerms would add the default group to them", PER_WORLD);
            }
        }
    }

    private boolean isUsable(String permission, OldHolder holder) {
        if (!DataConstraints.PERMISSION_TEST.test(permission)) {
            this.notes.add("Left out, because it is too long", permission + " of " + holder.name);
            return false;
        }
        NodeType<?> type = NodeBuilders.determineMostApplicable(permission).build().getType();
        if (type != NodeType.PERMISSION) {
            this.notes.add("Left out, because these permissions mean something else to LuckPerms", permission + " of " + holder.name);
            return false;
        }
        return true;
    }

    private void addGroups(Rules rules) {
        rules.data.groups.forEach((oldName, group) -> {
            String name = rules.rename(oldName);
            Nodes nodes = this.groups.computeIfAbsent(name, k -> new Nodes());
            nodes.add(rules, rules.ofGroup(oldName), rules.info.group(oldName));
            for (String parent : group.groups) {
                nodes.add(rules, Inheritance.builder(rules.rename(parent)).build());
            }
            if (!group.name.equals(name)) {
                nodes.add(rules, DisplayName.builder(group.name).build()); // the old plugins told others this name
            }
            if (!name.equals(oldName)) {
                this.notes.add("Groups with a new name", group.name + " is " + name);
            }
        });
        if (rules.data.defaultGroup != null && !rules.data.defaultGroup.equals(GroupManager.DEFAULT_GROUP_NAME)) {
            Nodes nodes = this.groups.computeIfAbsent(GroupManager.DEFAULT_GROUP_NAME, k -> new Nodes());
            nodes.add(rules, Inheritance.builder(rules.rename(rules.data.defaultGroup)).build());
            nodes.add(rules, DisplayName.builder(rules.data.groups.get(rules.data.defaultGroup).name).build());
        }
    }

    private void addUsers(Rules rules) {
        Set<String> names = new TreeSet<>();
        this.all.forEach(x -> names.addAll(x.data.users.keySet()));
        for (String name : names) {
            // someone who is not listed has the default group
            OldHolder user = rules.data.users.get(name);
            Nodes nodes = this.users.computeIfAbsent(name, k -> new Nodes());
            List<String> groups = user != null ? user.groups : rules.data.defaultGroup != null ? Collections.singletonList(rules.data.defaultGroup) : Collections.emptyList();
            for (String group : groups) {
                nodes.add(rules, Inheritance.builder(rules.rename(group)).build());
            }
            if (!groups.isEmpty()) {
                this.mainGroups.putIfAbsent(name, rules.rename(groups.get(0)));
            }
            if (user != null) {
                this.spelling.putIfAbsent(name, user.name);
                nodes.add(rules, rules.permissions.user(user, rules.userLists.get(name)), rules.info.user(user, user.info.keySet()));
            }
        }
    }

    private boolean isLikeUnlisted(String user) {
        Map<Node, Set<Rules>> unlisted = new HashMap<>();
        for (Rules rules : this.all) {
            if (rules.data.defaultGroup != null) {
                unlisted.computeIfAbsent(Inheritance.builder(rules.rename(rules.data.defaultGroup)).build(), k -> new HashSet<>()).add(rules);
            }
        }
        return this.users.get(user).nodes.equals(unlisted);
    }

    /** The main group of a player in LuckPerms is the one with the highest weight, so make that the one from the files. */
    private void addWeights() {
        Map<String, Integer> weights = new TreeMap<>();
        Map<String, List<List<String>>> choices = new TreeMap<>();
        for (Rules rules : this.all) {
            rules.data.users.forEach((name, user) -> {
                if (user.groups.size() > 1) {
                    List<String> groups = new ArrayList<>();
                    user.groups.forEach(x -> groups.add(rules.rename(x)));
                    choices.computeIfAbsent(name, k -> new ArrayList<>()).add(groups);
                }
            });
        }
        boolean changed = true;
        for (int i = 0; i <= this.groups.size() && changed; i++) {
            changed = false;
            for (List<List<String>> all : choices.values()) {
                for (List<String> groups : all) {
                    int highest = groups.stream().skip(1).mapToInt(x -> weights.getOrDefault(x, 0)).max().orElse(0);
                    if (weights.getOrDefault(groups.get(0), 0) <= highest) {
                        weights.put(groups.get(0), highest + 1);
                        changed = true;
                    }
                }
            }
        }
        if (changed) {
            this.notes.add("LuckPerms may show another one of their groups as the main one, because no order of the groups fits all of them", String.join(", ", choices.keySet()));
        }
        weights.forEach((group, weight) -> this.groups.get(group).always.add(Weight.builder(weight).build()));
    }

    int groupCount() {
        return this.groups.size();
    }

    /** The names of all players with more than the default group, as they are spelled in the files. */
    List<String> users() {
        List<String> names = new ArrayList<>();
        this.users.keySet().forEach(name -> names.add(this.spelling.get(name)));
        return names;
    }

    /** @param ids the id of a player, or null to leave them out */
    JsonObject export(Function<String, UUID> ids) {
        JsonObject groups = new JsonObject();
        this.groups.forEach((name, nodes) -> groups.add(name, nodes.toJson()));
        JsonObject users = new JsonObject();
        this.users.forEach((name, nodes) -> {
            UUID id = ids.apply(this.spelling.get(name));
            if (id != null) {
                JsonObject user = nodes.toJson();
                user.addProperty("username", this.spelling.get(name));
                user.addProperty("primaryGroup", this.mainGroups.getOrDefault(name, GroupManager.DEFAULT_GROUP_NAME));
                users.add(id.toString(), user);
            }
        });
        JsonObject json = new JsonObject();
        json.add("groups", groups);
        json.add("users", users);
        return json;
    }
}
