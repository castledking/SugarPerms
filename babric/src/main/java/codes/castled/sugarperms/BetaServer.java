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

package codes.castled.sugarperms;

import me.lucko.luckperms.common.loader.JarInJarClassLoader;
import me.lucko.luckperms.common.loader.LoaderBootstrap;
import me.lucko.luckperms.standalone.app.LuckPermsApplication;
import net.fabricmc.loader.api.FabricLoader;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.model.user.User;
import me.lucko.fabric.api.permissions.v0.*;
import net.fabricmc.fabric.api.util.TriState;
import net.luckperms.api.query.QueryOptions;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class BetaServer extends LuckPermsApplication {
    private static volatile BetaServer active;
    private final Map<UUID, String> online = new ConcurrentHashMap<>();
    private final Map<Object, UUID> players = new ConcurrentHashMap<>();
    private final Map<Object, String> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, Object> owners = new ConcurrentHashMap<>();
    private final Map<Object, SugarTabSession> sessions = new IdentityHashMap<>();
    private int tick;
    private CommandPolicy commands;
    private final PermissionCheckEvent permissions = BetaServer::check;
    private final OptionRequestEvent options = (player, key) -> {
        User user = user(player);
        QueryOptions query = query(player);
        return user == null || query == null ? Optional.empty()
                : Optional.ofNullable(user.getCachedData().getMetaData(query).getMetaValue(key));
    };
    private final JarInJarClassLoader loader;
    private final LoaderBootstrap engine;

    private BetaServer() {
        super(BetaServer::stop);
        loader = new JarInJarClassLoader(getClass().getClassLoader(), "luckperms-standalone.jarinjar");
        engine = loader.instantiatePlugin("me.lucko.luckperms.standalone.LPStandaloneBootstrap",
                LuckPermsApplication.class, this);
    }

    @Override public Path dataDirectory() {
        return FabricLoader.getInstance().getConfigDir().resolve("sugarperms").toAbsolutePath();
    }

    @Override public Map<UUID, String> onlineUsers() {
        return Map.copyOf(online);
    }

    @Override public UUID idFromName(String name) {
        return LegacyIdentity.beta(name);
    }

    public static void start() {
        BetaServer app = new BetaServer();
        try {
            java.nio.file.Files.createDirectories(app.dataDirectory());
            app.commands = new CommandPolicy(app.dataDirectory().resolve("commands.properties"), """
                    synthetic-command-permissions=false
                    # Only declared roots are managed. Use auto for retrocommands.command.<root>.
                    # command.whoami=auto
                    # command.msg=chat.private
                    """, false);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read commands.properties", e);
        }
        app.engine.onLoad();
        app.engine.onEnable();
        Objects.requireNonNull(app.getApi(), "LuckPerms failed to start");
        app.getApi().getContextManager().registerCalculator(new ContextCalculator<Object>() {
            @Override public void calculate(Object target, ContextConsumer consumer) {
                // each check comes with its world
            }

            @Override public ContextSet estimatePotentialContexts() {
                return ImmutableContextSet.builder().add("world", "world").add("world", "world_nether").build();
            }
        });
        active = app;
        PermissionCheckEvent.EVENT.register(app.permissions);
        OptionRequestEvent.EVENT.register(app.options);
        System.out.println("[SugarPerms] Babric ready. Use lp in the server console.");
    }

    public static void stop() {
        BetaServer app = active;
        active = null;
        if (app == null) return;
        PermissionCheckEvent.EVENT.unregister(app.permissions);
        OptionRequestEvent.EVENT.unregister(app.options);
        app.close();
        try {
            app.engine.onDisable();
        } finally {
            try {
                app.loader.close();
            } catch (IOException ex) {
                LOGGER.warn("Closing SugarPerms", ex);
            }
        }
    }

    public static boolean console(String input) {
        BetaServer app = active;
        String[] parts = input.trim().split("\\s+", 2);
        if (app == null || !parts[0].equalsIgnoreCase("lp")) return false;
        app.getCommandExecutor().execute(BetaConsole.INSTANCE, parts.length == 2 ? parts[1] : "")
                .exceptionally(error -> { LOGGER.error("Management command failed", error); return null; });
        return true;
    }

    public static void join(Object player, String name) {
        BetaServer app = active;
        if (app == null) return;
        UUID id = LegacyIdentity.beta(name);
        app.worlds.put(player, BetaWorld.current(player));
        app.online.put(id, name);
        app.owners.put(id, player);
        var users = app.getApi().getUserManager();
        users.savePlayerData(id, name).thenCompose(saved -> users.loadUser(id, name))
                .whenComplete((user, error) -> {
                    if (active != app) return;
                    if (error != null) {
                        LOGGER.error("Failed to load user {}", id, error);
                    } else if (app.owners.get(id) == player) {
                        app.players.put(player, id);
                        if (app.owners.get(id) != player) app.players.remove(player);
                        else System.out.println("[SugarPerms] Loaded " + id);
                    } else if (!app.owners.containsKey(id)) users.cleanupUser(user);
                });
    }

    public static void quit(Object player) {
        BetaServer app = active;
        if (app == null) return;
        app.owners.forEach((id, owner) -> {
            if (owner == player && app.owners.remove(id, player)) {
                app.online.remove(id);
                User user = app.getApi().getUserManager().getUser(id);
                if (user != null) app.getApi().getUserManager().cleanupUser(user);
            }
        });
        app.players.remove(player);
        app.sessions.remove(player);
        app.worlds.remove(player);
    }

    static int sync(Object player, boolean subscribe, java.util.function.Supplier<List<String>> snapshot,
                    java.util.function.Consumer<String> output) {
        BetaServer app = active;
        long now = System.nanoTime();
        SugarTabSession old = app.sessions.get(player);
        if (old != null && now - old.start < 2_000_000_000L) return 0;
        SugarTabSession session = new SugarTabSession(now, subscribe, snapshot, output);
        app.sessions.put(player, session);
        session.refresh();
        return 1;
    }

    public static void tick() {
        BetaServer app = active;
        if (app == null) return;
        app.worlds.replaceAll((player, old) -> {
            String world = BetaWorld.current(player);
            if (!old.equals(world)) app.sessions.remove(player); // the client forgets its list in another world
            return world;
        });
        if (++app.tick % 20 != 0) return;
        long now = System.nanoTime();
        app.sessions.entrySet().removeIf(entry -> {
            SugarTabSession session = entry.getValue();
            if (user(entry.getKey()) == null || session.expired(now)) return true;
            if (session.subscribe) {
                try {
                    session.refresh();
                } catch (RuntimeException error) {
                    LOGGER.warn("Stopping SugarTab sync after a command provider failed", error);
                    return true;
                }
            }
            return false;
        });
    }

    static User user(Object player) {
        BetaServer app = active;
        if (app == null || player == null) return null;
        UUID id = app.players.get(player);
        if (id == null || app.owners.get(id) != player) return null;
        return app.getApi().getUserManager().getUser(id);
    }

    public static String commandPermission(String root) {
        BetaServer app = active;
        return app == null ? null : app.commands.permission(root, "retrocommands.command." + root);
    }

    private static QueryOptions query(Object player) {
        BetaServer app = active;
        if (app == null || player == null) return null;
        String world = app.worlds.get(player);
        if (world == null) return null;
        var base = app.getApi().getContextManager().getStaticQueryOptions();
        var contexts = base.context().mutableCopy();
        contexts.add("world", world);
        return base.toBuilder().context(contexts).build();
    }

    /** A managed node can only take a command away, never give one. */
    static boolean allow(boolean nativeAllowed, TriState answer) {
        return nativeAllowed && answer.orElse(true);
    }

    static TriState check(Object player, String permission) {
        User user = user(player);
        QueryOptions query = query(player);
        if (user == null || query == null) return TriState.FALSE;
        return switch (user.getCachedData().getPermissionData(query).checkPermission(permission)) {
            case TRUE -> TriState.TRUE;
            case FALSE -> TriState.FALSE;
            case UNDEFINED -> TriState.DEFAULT;
        };
    }
}
