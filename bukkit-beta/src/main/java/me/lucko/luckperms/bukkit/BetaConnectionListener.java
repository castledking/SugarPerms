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

import codes.castled.sugarperms.BetaText;
import me.lucko.luckperms.bukkit.inject.permissible.LuckPermsPermissible;
import me.lucko.luckperms.bukkit.inject.permissible.PermissibleInjector;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.locale.Message;
import me.lucko.luckperms.common.locale.TranslationManager;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.plugin.util.AbstractConnectionListener;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerPreLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Loads a player's data before they join.
 *
 * <p>Each server has its own way to do that without holding up the main thread. Poseidon 2 has an
 * event for it. CraftBukkit 1060 calls the old event on a login thread. Poseidon 1 and UberBukkit
 * may call it on the main thread, but can put a login on hold.</p>
 */
public class BetaConnectionListener extends AbstractConnectionListener {
    private static final int LAST_RESORT_SECONDS = 5;

    private final LPBukkitPlugin plugin;
    private final Thread mainThread = Thread.currentThread();
    private final boolean canPauseLogins;

    public BetaConnectionListener(LPBukkitPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
        this.canPauseLogins = hasMethod(PlayerPreLoginEvent.class, "addConnectionPause", Plugin.class, String.class);
    }

    public void register() {
        BetaEvents events = this.plugin.getEvents();
        if (!registerAsyncPreLogin(events)) {
            events.on(Event.Type.PLAYER_PRELOGIN, Event.Priority.Low, PlayerPreLoginEvent.class, this::onPreLogin);
        }
        events.on(Event.Type.PLAYER_LOGIN, Event.Priority.Lowest, PlayerLoginEvent.class, this::onLogin);
        events.on(Event.Type.PLAYER_LOGIN, Event.Priority.Monitor, PlayerLoginEvent.class, this::onLoginMonitor);
        events.on(Event.Type.PLAYER_JOIN, Event.Priority.Lowest, PlayerJoinEvent.class, this::onJoin);
        events.on(Event.Type.PLAYER_QUIT, Event.Priority.Monitor, PlayerQuitEvent.class, this::onQuit);
    }

    // before the login

    private boolean registerAsyncPreLogin(Listener listener) {
        try {
            Class<?> type = Class.forName("org.bukkit.event.player.AsyncPlayerPreLoginEvent");
            Method name = type.getMethod("getName");
            Method id = type.getMethod("getUniqueId");
            Method result = type.getMethod("getResult");
            Method kick = type.getMethod("setKickMessage", String.class);
            Method setResult = type.getMethod("setResult", result.getReturnType());
            Object denied = constant(result.getReturnType(), "KICK_OTHER");
            EventExecutor executor = (l, event) -> {
                if (!type.isInstance(event)) {
                    return;
                }
                try {
                    if (!"ALLOWED".equals(String.valueOf(result.invoke(event)))) {
                        return;
                    }
                    String player = (String) name.invoke(event);
                    if (!load(this.plugin.getIdentity().choose(player, (UUID) id.invoke(event)), player)) {
                        setResult.invoke(event, denied);
                        kick.invoke(event, text(Message.LOADING_DATABASE_ERROR.build()));
                    }
                } catch (ReflectiveOperationException e) {
                    this.plugin.getLogger().severe("Unable to process a login", e);
                }
            };
            PluginManager.class.getMethod("registerEvent", Class.class, Listener.class, EventPriority.class, EventExecutor.class, Plugin.class)
                    .invoke(this.plugin.getBootstrap().getServer().getPluginManager(), type, listener, EventPriority.LOW, executor, this.plugin.getLoader());
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private void onPreLogin(PlayerPreLoginEvent e) {
        if (e.getResult() != PlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        String name = e.getName();
        UUID uniqueId = this.plugin.getIdentity().beforeLogin(name);
        if (Thread.currentThread() != this.mainThread) {
            if (!load(uniqueId, name)) {
                e.disallow(PlayerPreLoginEvent.Result.KICK_OTHER, text(Message.LOADING_DATABASE_ERROR.build()));
            }
        } else if (this.canPauseLogins) {
            LoginPause.hold(this, e, uniqueId, name);
        }
        // otherwise onLogin has to do it
    }

    /** Only touched on servers which have login pauses. */
    private static final class LoginPause {
        static void hold(BetaConnectionListener listener, PlayerPreLoginEvent e, UUID uniqueId, String name) {
            LPBukkitPlugin plugin = listener.plugin;
            com.projectposeidon.johnymuffin.ConnectionPause pause = e.addConnectionPause(plugin.getLoader(), "permissions");
            CompletableFuture.supplyAsync(() -> listener.load(uniqueId, name), plugin.getBootstrap().getScheduler().async())
                    // The event is over by the next tick. Ending the pause any earlier would let the
                    // player in before the plugins after this one had a say.
                    .whenComplete((loaded, error) -> plugin.getBootstrap().getScheduler().executeSync(() -> {
                        if (!Boolean.TRUE.equals(loaded)) {
                            e.cancelPlayerLogin(text(Message.LOADING_DATABASE_ERROR.build()));
                        }
                        e.removeConnectionPause(pause);
                    }));
        }
    }

    private boolean load(UUID uniqueId, String name) {
        if (this.plugin.getConfiguration().get(ConfigKeys.DEBUG_LOGINS)) {
            this.plugin.getLogger().info("Processing pre-login for " + uniqueId + " - " + name);
        }
        try {
            User user = loadUser(uniqueId, name);
            recordConnection(uniqueId);
            this.plugin.getEventDispatcher().dispatchPlayerLoginProcess(uniqueId, name, user);
            return true;
        } catch (Exception ex) {
            this.plugin.getLogger().severe("Exception occurred whilst loading data for " + uniqueId + " - " + name, ex);
            this.plugin.getEventDispatcher().dispatchPlayerLoginProcess(uniqueId, name, null);
            return false;
        }
    }

    // the login itself, always on the main thread

    private void onLogin(PlayerLoginEvent e) {
        Player player = e.getPlayer();
        UUID uniqueId = this.plugin.getIdentity().of(player);

        if (this.plugin.getConfiguration().get(ConfigKeys.DEBUG_LOGINS)) {
            this.plugin.getLogger().info("Processing login for " + uniqueId + " - " + player.getName());
        }

        User user = this.plugin.getUserManager().getIfLoaded(uniqueId);
        if (user == null) {
            if (e.getResult() != PlayerLoginEvent.Result.ALLOWED) {
                return; // banned or not whitelisted
            }
            // The server skipped the pre-login. Waiting is bad, but nothing else is left to try.
            try {
                CompletableFuture.runAsync(() -> load(uniqueId, player.getName()), this.plugin.getBootstrap().getScheduler().async())
                        .get(LAST_RESORT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception ex) {
                this.plugin.getLogger().warn("Data for " + uniqueId + " - " + player.getName() + " took too long to load.");
            }
            user = this.plugin.getUserManager().getIfLoaded(uniqueId);
            if (user == null) {
                deny(e, Message.LOADING_STATE_ERROR.build());
                return;
            }
        }
        handleLoggedIn(uniqueId);

        try {
            PermissibleInjector.inject(player, new LuckPermsPermissible(player, user, this.plugin));
        } catch (Throwable t) {
            this.plugin.getLogger().warn("Exception thrown when setting up permissions for " +
                    uniqueId + " - " + player.getName() + " - denying login.", t);
            deny(e, Message.LOADING_SETUP_ERROR.build());
            return;
        }

        if (!this.plugin.getConfiguration().get(ConfigKeys.OPS_ENABLED) && player.isOp()) {
            player.setOp(false);
        }
        this.plugin.getContextManager().signalContextUpdate(player);
    }

    private void onLoginMonitor(PlayerLoginEvent e) {
        // Another plugin may have let the player in after all. Not without permissions.
        if (e.getResult() == PlayerLoginEvent.Result.ALLOWED && PermissibleInjector.get(e.getPlayer()) == null) {
            this.plugin.getLogger().severe("Player connection was re-allowed for " + e.getPlayer().getName());
            deny(e, Message.LOADING_STATE_ERROR.build());
        }
    }

    private void onJoin(PlayerJoinEvent e) {
        Player player = e.getPlayer();
        this.plugin.getBootstrap().addOnline(this.plugin.getContextManager().getUniqueId(player), player);
    }

    private void onQuit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        UUID uniqueId = this.plugin.getContextManager().getUniqueId(player);
        this.plugin.getBootstrap().removeOnline(uniqueId, player);
        handleDisconnect(uniqueId);

        // One tick later, so that plugins listening after us can still check permissions
        this.plugin.getBootstrap().getScheduler().executeSync(() -> {
            try {
                PermissibleInjector.uninject(player, true);
            } catch (Exception ex) {
                this.plugin.getLogger().severe("Exception thrown when unloading permissions from " +
                        uniqueId + " - " + player.getName(), ex);
            }
            if (this.plugin.getConfiguration().get(ConfigKeys.AUTO_OP)) {
                player.setOp(false);
            }
        });
    }

    private static void deny(PlayerLoginEvent e, Component reason) {
        e.disallow(PlayerLoginEvent.Result.KICK_OTHER, text(reason));
    }

    private static String text(Component message) {
        String text = LegacyComponentSerializer.legacySection().serialize(TranslationManager.render(message));
        String line = BetaText.line(text.replace('\n', ' '));
        // the packet takes no more than 100 characters
        return line.length() > 100 ? line.substring(0, line.lastIndexOf(' ', 97)) + "..." : line;
    }

    private static Object constant(Class<?> type, String name) {
        for (Object value : type.getEnumConstants()) {
            if (((Enum<?>) value).name().equals(name)) {
                return value;
            }
        }
        throw new IllegalStateException(type + " has no " + name);
    }

    private static boolean hasMethod(Class<?> type, String name, Class<?>... parameters) {
        try {
            type.getMethod(name, parameters);
            return true;
        } catch (NoSuchMethodException | LinkageError e) {
            return false;
        }
    }
}
