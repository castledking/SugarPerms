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

package com.nijikokun.bukkit.Permissions;

import com.nijiko.permissions.PermissionHandler;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.context.Context;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.model.PermissionHolder;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.MetaNode;
import net.luckperms.api.node.types.PrefixNode;
import net.luckperms.api.node.types.SuffixNode;
import net.luckperms.api.platform.PlayerAdapter;
import net.luckperms.api.query.Flag;
import net.luckperms.api.query.QueryOptions;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.config.Configuration;

import java.io.File;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Answers from SugarPerms.
 *
 * <p>A question about a player goes to {@link Player#hasPermission}, so denials, defaults, operators and
 * attachments count as they do for every other plugin. The rest only looks at data that is in memory,
 * because plugins ask on the main thread: of users that is whoever is online. Nothing here changes data.</p>
 */
final class LuckPermsHandler extends PermissionHandler {
    private final Server server;
    private final Logger log;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    LuckPermsHandler(Server server, Logger log) {
        this.server = server;
        this.log = log;
    }

    /** A user or group, and the world they are asked about. */
    private static final class Subject {
        private final PermissionHolder holder;
        private final QueryOptions options;

        private Subject(PermissionHolder holder, QueryOptions options) {
            this.holder = holder;
            this.options = options;
        }

        private CachedMetaData meta() {
            return this.holder.getCachedData().getMetaData(this.options);
        }

        /** What is set for them directly, those of the most specific world first. */
        private <T extends Node> Stream<T> own(NodeType<T> type) {
            QueryOptions options = this.options.toBuilder().flag(Flag.RESOLVE_INHERITANCE, false).build();
            return this.holder.resolveInheritedNodes(type, options).stream().filter(Node::getValue);
        }
    }

    private static LuckPerms api() {
        try {
            return LuckPermsProvider.get();
        } catch (IllegalStateException e) {
            return null; // before it starts and after it stops
        }
    }

    private void report(String message) {
        if (this.reported.add(message)) {
            this.log.warning("[Permissions] " + message);
        }
    }

    private void unsupported(String method) {
        report("A plugin called " + method + ", which does nothing. Use /lp to change permissions.");
    }

    private Player online(String name) {
        Player other = null;
        for (Player player : this.server.getOnlinePlayers()) {
            if (player.getName().equals(name)) {
                return player;
            }
            if (player.getName().equalsIgnoreCase(name)) {
                other = player; // plugins keep names in lower case, and only one of them can be online
            }
        }
        return other;
    }

    private QueryOptions in(String world, QueryOptions options) {
        if (world == null || options.context().contains(DefaultContextKeys.WORLD_KEY, world)) {
            return options;
        }
        ImmutableContextSet.Builder contexts = ImmutableContextSet.builder();
        for (Context context : options.context()) {
            if (!context.getKey().equals(DefaultContextKeys.WORLD_KEY) && !context.getKey().equals(DefaultContextKeys.DIMENSION_TYPE_KEY)) {
                contexts.add(context);
            }
        }
        World loaded = this.server.getWorld(world);
        if (loaded != null) {
            contexts.add(DefaultContextKeys.WORLD_KEY, world);
            if (loaded.getEnvironment() == World.Environment.NORMAL) {
                contexts.add(DefaultContextKeys.DIMENSION_TYPE_KEY, "overworld");
            } else if (loaded.getEnvironment() == World.Environment.NETHER) {
                contexts.add(DefaultContextKeys.DIMENSION_TYPE_KEY, "the_nether");
            }
        }
        return options.toBuilder().context(contexts.build()).build();
    }

    private static boolean isIn(Player player, String world) {
        return world == null || player.getWorld().getName().equalsIgnoreCase(world);
    }

    private Subject user(String world, String name) {
        LuckPerms api = api();
        if (api == null || name == null) {
            return null;
        }
        Player player = online(name);
        if (player != null) {
            try {
                PlayerAdapter<Player> players = api.getPlayerAdapter(Player.class);
                QueryOptions options = players.getQueryOptions(player);
                return new Subject(players.getUser(player), isIn(player, world) ? options : in(world, options));
            } catch (IllegalStateException e) {
                return null; // on their way out
            }
        }
        User user = api.getUserManager().getUser(name); // about to join
        if (user == null) {
            report("A plugin asked for the groups or permissions of someone who isn't online. It gets no answer for them.");
            return null;
        }
        return new Subject(user, in(world, api.getContextManager().getStaticQueryOptions()));
    }

    /**
     * What plugins call a group: the display name, if it has one. Old group names could have spaces and capital
     * letters, and an import of old files keeps them that way.
     */
    private static String name(Group group, QueryOptions options) {
        String displayName = group.getDisplayName(options);
        return displayName != null ? displayName : group.getName();
    }

    private Subject group(String world, String name) {
        LuckPerms api = api();
        if (api == null || name == null || name.isEmpty()) {
            return null;
        }
        QueryOptions options = in(world, api.getContextManager().getStaticQueryOptions());
        Group own = api.getGroupManager().getGroup(name.toLowerCase(Locale.ROOT));
        if (own != null && name(own, options).equalsIgnoreCase(name)) {
            return new Subject(own, options);
        }
        // "default" can have the display name of the group it stands for, so that one goes first
        Group found = api.getGroupManager().getLoadedGroups().stream().filter(x -> name(x, options).equalsIgnoreCase(name))
                .min(Comparator.comparing((Group x) -> x.getName().equals("default")).thenComparing(Group::getName)).orElse(own);
        return found == null ? null : new Subject(found, options);
    }

    @Override
    public boolean has(Player player, String permission) {
        return player != null && permission != null && player.hasPermission(permission);
    }

    @Override
    public boolean permission(Player player, String permission) {
        return has(player, permission);
    }

    @Override
    public boolean has(String world, String user, String permission) {
        if (user == null || permission == null) {
            return false;
        }
        Player player = online(user);
        if (player != null && isIn(player, world)) {
            return player.hasPermission(permission);
        }
        Subject subject = user(world, user);
        return subject != null && subject.holder.getCachedData().getPermissionData(subject.options).checkPermission(permission).asBoolean();
    }

    @Override
    public boolean permission(String world, String user, String permission) {
        return has(world, user, permission);
    }

    /** Null for someone who isn't online. */
    @Override
    public String getGroup(String world, String user) {
        Subject subject = user(world, user);
        if (subject == null) {
            return null;
        }
        String main = subject.meta().getPrimaryGroup();
        main = main != null ? main : ((User) subject.holder).getPrimaryGroup();
        Group group = api().getGroupManager().getGroup(main);
        return group != null ? name(group, subject.options) : main;
    }

    /** Their main group first, then all others, also inherited ones. */
    @Override
    public String[] getGroups(String world, String user) {
        Subject subject = user(world, user);
        if (subject == null) {
            return new String[0];
        }
        Set<String> groups = new LinkedHashSet<>();
        groups.add(getGroup(world, user));
        for (Group group : subject.holder.getInheritedGroups(subject.options)) {
            groups.add(name(group, subject.options));
        }
        return groups.toArray(new String[0]);
    }

    @Override
    public boolean inGroup(String world, String user, String group) {
        Subject subject = user(world, user);
        return subject != null && subject.holder.getInheritedGroups(subject.options).stream()
                .anyMatch(x -> x.getName().equalsIgnoreCase(group) || name(x, subject.options).equalsIgnoreCase(group));
    }

    @Override
    public boolean inSingleGroup(String world, String user, String group) {
        String name = getGroup(world, user);
        return name != null && name.equalsIgnoreCase(group);
    }

    /** With colors, but only those that exist in Beta. */
    private static String colored(String text) {
        return text == null ? "" : text.replaceAll("&([0-9a-fA-F])", "§$1");
    }

    private static String prefix(Subject subject) {
        return subject == null ? null : colored(subject.meta().getPrefix());
    }

    private static String suffix(Subject subject) {
        return subject == null ? null : colored(subject.meta().getSuffix());
    }

    /** The old files said this per group. Here it is the meta value "build", and everyone may build without it. */
    private static boolean build(Subject subject) {
        return subject == null || !"false".equalsIgnoreCase(subject.meta().getMetaValue("build"));
    }

    @Override
    public String getGroupPrefix(String world, String group) {
        return prefix(group(world, group));
    }

    @Override
    public String getGroupSuffix(String world, String group) {
        return suffix(group(world, group));
    }

    @Override
    public boolean canGroupBuild(String world, String group) {
        return build(group(world, group));
    }

    @Override
    public String getUserPrefix(String world, String user) {
        return prefix(user(world, user));
    }

    @Override
    public String getUserSuffix(String world, String user) {
        return suffix(user(world, user));
    }

    @Override
    public boolean canUserBuild(String world, String user) {
        return build(user(world, user));
    }

    @Override
    public String getPrimaryGroup(String world, String user) {
        return getGroup(world, user);
    }

    /** What the old files had below "info" is a meta value here. */
    private static String info(Subject subject, String key) {
        if (subject == null || key == null) {
            return null;
        }
        switch (key) {
            case "prefix": return subject.meta().getPrefix();
            case "suffix": return subject.meta().getSuffix();
            default: return subject.meta().getMetaValue(key);
        }
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static int integer(String value) {
        return (int) decimal(value);
    }

    private static double decimal(String value) {
        try {
            return value == null ? -1 : Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String groupInfo(String world, String group, String key) {
        return info(group(world, group), key);
    }

    /** Only what is set for the user, because plugins ask for the group on their own if this is empty. */
    private String userInfo(String world, String user, String key) {
        Subject subject = user(world, user);
        if (subject == null || key == null) {
            return null;
        }
        switch (key) {
            case "prefix": return subject.own(NodeType.PREFIX).max(Comparator.comparingInt(PrefixNode::getPriority)).map(PrefixNode::getMetaValue).orElse(null);
            case "suffix": return subject.own(NodeType.SUFFIX).max(Comparator.comparingInt(SuffixNode::getPriority)).map(SuffixNode::getMetaValue).orElse(null);
            default: return subject.own(NodeType.META).filter(x -> x.getMetaKey().equalsIgnoreCase(key)).map(MetaNode::getMetaValue).findFirst().orElse(null);
        }
    }

    private String anyInfo(String world, String user, String key) {
        return info(user(world, user), key);
    }

    @Override
    public String getGroupPermissionString(String world, String group, String key) {
        return text(groupInfo(world, group, key));
    }

    @Override
    public int getGroupPermissionInteger(String world, String group, String key) {
        return integer(groupInfo(world, group, key));
    }

    @Override
    public boolean getGroupPermissionBoolean(String world, String group, String key) {
        return Boolean.parseBoolean(groupInfo(world, group, key));
    }

    @Override
    public double getGroupPermissionDouble(String world, String group, String key) {
        return decimal(groupInfo(world, group, key));
    }

    @Override
    public String getUserPermissionString(String world, String user, String key) {
        return text(userInfo(world, user, key));
    }

    @Override
    public int getUserPermissionInteger(String world, String user, String key) {
        return integer(userInfo(world, user, key));
    }

    @Override
    public boolean getUserPermissionBoolean(String world, String user, String key) {
        return Boolean.parseBoolean(userInfo(world, user, key));
    }

    @Override
    public double getUserPermissionDouble(String world, String user, String key) {
        return decimal(userInfo(world, user, key));
    }

    @Override
    public String getPermissionString(String world, String user, String key) {
        return text(anyInfo(world, user, key));
    }

    @Override
    public int getPermissionInteger(String world, String user, String key) {
        return integer(anyInfo(world, user, key));
    }

    @Override
    public boolean getPermissionBoolean(String world, String user, String key) {
        return Boolean.parseBoolean(anyInfo(world, user, key));
    }

    @Override
    public double getPermissionDouble(String world, String user, String key) {
        return decimal(anyInfo(world, user, key));
    }

    // Without a world, it is the one where the player is.

    @Override
    public String getGroup(String user) {
        return getGroup(null, user);
    }

    @Override
    public String[] getGroups(String user) {
        return getGroups(null, user);
    }

    @Override
    public boolean inGroup(String user, String group) {
        return inGroup(null, user, group);
    }

    @Override
    public String getGroupPrefix(String group) {
        return getGroupPrefix(null, group);
    }

    @Override
    public String getGroupSuffix(String group) {
        return getGroupSuffix(null, group);
    }

    @Override
    public boolean canGroupBuild(String group) {
        return canGroupBuild(null, group);
    }

    @Override
    public String getGroupPermissionString(String group, String key) {
        return getGroupPermissionString(null, group, key);
    }

    @Override
    public int getGroupPermissionInteger(String group, String key) {
        return getGroupPermissionInteger(null, group, key);
    }

    @Override
    public boolean getGroupPermissionBoolean(String group, String key) {
        return getGroupPermissionBoolean(null, group, key);
    }

    @Override
    public double getGroupPermissionDouble(String group, String key) {
        return getGroupPermissionDouble(null, group, key);
    }

    @Override
    public String getUserPermissionString(String user, String key) {
        return getUserPermissionString(null, user, key);
    }

    @Override
    public int getUserPermissionInteger(String user, String key) {
        return getUserPermissionInteger(null, user, key);
    }

    @Override
    public boolean getUserPermissionBoolean(String user, String key) {
        return getUserPermissionBoolean(null, user, key);
    }

    @Override
    public double getUserPermissionDouble(String user, String key) {
        return getUserPermissionDouble(null, user, key);
    }

    @Override
    public String getPermissionString(String user, String key) {
        return getPermissionString(null, user, key);
    }

    @Override
    public int getPermissionInteger(String user, String key) {
        return getPermissionInteger(null, user, key);
    }

    @Override
    public boolean getPermissionBoolean(String user, String key) {
        return getPermissionBoolean(null, user, key);
    }

    @Override
    public double getPermissionDouble(String user, String key) {
        return getPermissionDouble(null, user, key);
    }

    // There are no files to change, load or save.

    @Override
    public void addGroupInfo(String world, String group, String key, Object value) {
        unsupported("addGroupInfo");
    }

    @Override
    public void removeGroupInfo(String world, String group, String key) {
        unsupported("removeGroupInfo");
    }

    @Override
    public void addUserPermission(String world, String user, String permission) {
        unsupported("addUserPermission");
    }

    @Override
    public void removeUserPermission(String world, String user, String permission) {
        unsupported("removeUserPermission");
    }

    @Override
    public void load(String world, Configuration configuration) {
        unsupported("load");
    }

    @Override
    public boolean loadWorld(String world) {
        return checkWorld(world);
    }

    @Override
    public boolean checkWorld(String world) {
        return world != null && this.server.getWorld(world) != null;
    }

    @Override
    public boolean reload(String world) {
        return checkWorld(world);
    }

    @Override
    public void setDefaultWorld(String world) {
    }

    @Override
    public void setDirectory(File directory) {
    }

    @Override
    public void forceLoadWorld(String world) {
    }

    @Override
    public void load() {
    }

    @Override
    public void reload() {
    }

    @Override
    public void save(String world) {
    }

    @Override
    public void saveAll() {
    }

    // SugarPerms has its own cache, which is always up to date.

    @Override
    public void setCache(Map<String, Boolean> cache) {
    }

    @Override
    public void setCache(String world, Map<String, Boolean> cache) {
    }

    @Override
    public void setCacheItem(String user, String permission, boolean value) {
    }

    @Override
    public void setCacheItem(String world, String user, String permission, boolean value) {
    }

    @Override
    public Map<String, Boolean> getCache() {
        return Collections.emptyMap();
    }

    @Override
    public Map<String, Boolean> getCache(String world) {
        return Collections.emptyMap();
    }

    @Override
    public boolean getCacheItem(String user, String permission) {
        return has(null, user, permission);
    }

    @Override
    public boolean getCacheItem(String world, String user, String permission) {
        return has(world, user, permission);
    }

    @Override
    public void removeCachedItem(String user, String permission) {
    }

    @Override
    public void removeCachedItem(String world, String user, String permission) {
    }

    @Override
    public void clearCache() {
    }

    @Override
    public void clearCache(String world) {
    }

    @Override
    public void clearAllCache() {
    }
}
