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

import com.google.common.collect.ImmutableList;
import me.lucko.luckperms.common.loader.LoaderBootstrap;
import me.lucko.luckperms.common.plugin.bootstrap.BootstrappedWithLoader;
import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.classpath.ClassPathAppender;
import me.lucko.luckperms.common.plugin.classpath.JarInJarClassPathAppender;
import me.lucko.luckperms.common.plugin.logging.JavaPluginLogger;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import net.luckperms.api.platform.Platform;
import org.bukkit.Server;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Bootstrap plugin for LuckPerms running on CraftBukkit for Beta 1.7.3 and the servers based on it.
 *
 * <p>Named like the modern one, because the permission classes compiled from there refer to it.</p>
 */
public class LPBukkitBootstrap implements LuckPermsBootstrap, LoaderBootstrap, BootstrappedWithLoader {
    private final JavaPlugin loader;
    private final PluginLogger logger;
    private final BetaSchedulerAdapter schedulerAdapter;
    private final ClassPathAppender classPathAppender;
    private final LPBukkitPlugin plugin;

    // The server can't look players up by the ids used here, and its list isn't safe to read from other threads.
    private final Map<UUID, Player> online = new ConcurrentHashMap<>();

    private Instant startTime;
    private final CountDownLatch loadLatch = new CountDownLatch(1);
    private final CountDownLatch enableLatch = new CountDownLatch(1);
    private volatile boolean serverStopping = false;

    public LPBukkitBootstrap(JavaPlugin loader) {
        this.loader = loader;
        this.logger = new JavaPluginLogger(new PrefixedLogger());
        this.schedulerAdapter = new BetaSchedulerAdapter(this);
        this.classPathAppender = new JarInJarClassPathAppender(getClass().getClassLoader());
        this.plugin = new LPBukkitPlugin(this);
    }

    // provide adapters

    @Override
    public JavaPlugin getLoader() {
        return this.loader;
    }

    public Server getServer() {
        return this.loader.getServer();
    }

    @Override
    public PluginLogger getPluginLogger() {
        return this.logger;
    }

    @Override
    public BetaSchedulerAdapter getScheduler() {
        return this.schedulerAdapter;
    }

    @Override
    public ClassPathAppender getClassPathAppender() {
        return this.classPathAppender;
    }

    public ConsoleCommandSender getConsole() {
        return new ConsoleCommandSender(getServer());
    }

    // lifecycle

    @Override
    public void onLoad() {
        try {
            this.plugin.load();
        } finally {
            this.loadLatch.countDown();
        }
    }

    @Override
    public void onEnable() {
        this.serverStopping = false;
        this.startTime = Instant.now();
        try {
            this.plugin.enable();
        } finally {
            this.enableLatch.countDown();
        }
    }

    @Override
    public void onDisable() {
        this.serverStopping = true;
        this.plugin.disable();
    }

    @Override
    public CountDownLatch getEnableLatch() {
        return this.enableLatch;
    }

    @Override
    public CountDownLatch getLoadLatch() {
        return this.loadLatch;
    }

    public boolean isServerStopping() {
        return this.serverStopping;
    }

    // provide information about the plugin

    @Override
    public String getVersion() {
        return this.loader.getDescription().getVersion();
    }

    @Override
    public Instant getStartupTime() {
        return this.startTime;
    }

    // provide information about the platform

    @Override
    public Platform.Type getType() {
        return Platform.Type.BUKKIT;
    }

    @Override
    public String getServerBrand() {
        return getServer().getName();
    }

    @Override
    public String getServerVersion() {
        return getServer().getVersion();
    }

    @Override
    public Path getDataDirectory() {
        return this.loader.getDataFolder().toPath().toAbsolutePath();
    }

    public void addOnline(UUID uniqueId, Player player) {
        this.online.put(uniqueId, player);
    }

    public void removeOnline(UUID uniqueId, Player player) {
        // Bukkit players with the same name are equal, and a second login replaces the first.
        this.online.computeIfPresent(uniqueId, (id, current) -> current == player ? null : current);
    }

    @Override
    public Optional<Player> getPlayer(UUID uniqueId) {
        return Optional.ofNullable(this.online.get(uniqueId));
    }

    @Override
    public Optional<UUID> lookupUniqueId(String username) {
        Optional<UUID> online = this.online.entrySet().stream()
                .filter(e -> e.getValue().getName().equalsIgnoreCase(username))
                .map(Map.Entry::getKey)
                .findFirst();
        return online.isPresent() ? online : Optional.ofNullable(this.plugin.getIdentity().lookup(username));
    }

    @Override
    public Optional<String> lookupUsername(UUID uniqueId) {
        Optional<String> online = getPlayer(uniqueId).map(Player::getName);
        return online.isPresent() ? online : Optional.ofNullable(this.plugin.getIdentity().nameOf(uniqueId));
    }

    @Override
    public int getPlayerCount() {
        return this.online.size();
    }

    @Override
    public Collection<String> getPlayerList() {
        return this.online.values().stream().map(Player::getName).collect(Collectors.toList());
    }

    public Collection<Player> getPlayers() {
        return ImmutableList.copyOf(this.online.values());
    }

    @Override
    public Collection<UUID> getOnlinePlayers() {
        return ImmutableList.copyOf(this.online.keySet());
    }

    @Override
    public boolean isPlayerOnline(UUID uniqueId) {
        return this.online.containsKey(uniqueId);
    }

    /** Plugins have no logger of their own in this version, they share the one of the server. */
    private static final class PrefixedLogger extends Logger {
        private static final Logger SERVER = Logger.getLogger("Minecraft");

        private PrefixedLogger() {
            super("LuckPerms", null);
            setParent(SERVER);
            setLevel(Level.ALL);
        }

        @Override
        public void log(LogRecord record) {
            record.setMessage("[LuckPerms] " + record.getMessage());
            super.log(record);
        }
    }
}
