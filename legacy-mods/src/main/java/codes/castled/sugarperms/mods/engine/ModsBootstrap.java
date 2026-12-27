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

import codes.castled.sugarperms.mods.Game;
import codes.castled.sugarperms.mods.Hooks;
import codes.castled.sugarperms.mods.Log;
import com.google.common.collect.ImmutableList;
import me.lucko.luckperms.common.plugin.bootstrap.BootstrappedWithLoader;
import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.classpath.ClassPathAppender;
import me.lucko.luckperms.common.plugin.classpath.JarInJarClassPathAppender;
import me.lucko.luckperms.common.plugin.logging.JavaPluginLogger;
import me.lucko.luckperms.common.plugin.logging.Log4jPluginLogger;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import net.luckperms.api.platform.Platform;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

/** Bootstrap for servers with Forge, Fabric or Quilt before Minecraft 1.13. */
public class ModsBootstrap implements LuckPermsBootstrap, BootstrappedWithLoader, Hooks.Engine {
    private final Game game;
    private final PluginLogger logger = Log.isLog4j() ? Log4j.logger() : new JavaPluginLogger(Log.java());
    private final ModsSchedulerAdapter schedulerAdapter;
    private final ClassPathAppender classPathAppender;
    private final ModsPlugin plugin;
    private final Map<UUID, ModsPlayer> online = new ConcurrentHashMap<>();

    private Instant startTime;
    private final CountDownLatch loadLatch = new CountDownLatch(1);
    private final CountDownLatch enableLatch = new CountDownLatch(1);
    private volatile boolean stopping = false;

    public ModsBootstrap(Game game) {
        this.game = game;
        this.schedulerAdapter = new ModsSchedulerAdapter(this);
        this.classPathAppender = new JarInJarClassPathAppender(getClass().getClassLoader());
        this.plugin = new ModsPlugin(this);
    }

    public Game getGame() {
        return this.game;
    }

    /** Only loaded if there is Log4j. */
    private static final class Log4j {
        private static PluginLogger logger() {
            return new Log4jPluginLogger(LogManager.getLogger("LuckPerms"));
        }
    }

    // provide adapters

    @Override
    public Object getLoader() {
        return this.game;
    }

    @Override
    public PluginLogger getPluginLogger() {
        return this.logger;
    }

    @Override
    public ModsSchedulerAdapter getScheduler() {
        return this.schedulerAdapter;
    }

    @Override
    public ClassPathAppender getClassPathAppender() {
        return this.classPathAppender;
    }

    // lifecycle

    @Override
    public void onLoad() {
        this.startTime = Instant.now();
        try {
            this.plugin.load();
        } finally {
            this.loadLatch.countDown();
        }
    }

    @Override
    public void onEnable() {
        try {
            this.plugin.enable();
        } finally {
            this.enableLatch.countDown();
        }
    }

    @Override
    public void onDisable() {
        this.stopping = true;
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
        return this.stopping;
    }

    // called by the game

    @Override
    public void tick() {
        this.schedulerAdapter.tick();
        this.plugin.getCommandPermissions().discover();
        for (ModsPlayer player : this.online.values()) {
            if (player.hasMoved()) {
                this.plugin.getContextManager().signalContextUpdate(player);
            }
        }
    }

    @Override
    public boolean login(Object handler) {
        return this.plugin.getConnectionListener().login(handler);
    }

    @Override
    public void join(Object entity) {
        this.plugin.getConnectionListener().join(entity);
    }

    @Override
    public void respawn(Object entity) {
        ModsPlayer player = getPlayer(entity);
        if (player != null) {
            player.setEntity(entity);
            this.plugin.getContextManager().signalContextUpdate(player);
        }
    }

    @Override
    public void quit(Object entity) {
        this.plugin.getConnectionListener().quit(entity);
    }

    @Override
    public Boolean canUse(Object command, Object source) {
        return this.plugin.getCommandPermissions().canUse(command, source);
    }

    @Override
    public Boolean check(Object profile, String permission) {
        ModsPlayer player = this.online.get(this.game.id(profile));
        return player == null ? null : ModsCommandPermissions.answer(player.check(permission));
    }

    @Override
    public String option(Object profile, String key) {
        ModsPlayer player = this.online.get(this.game.id(profile));
        return player == null ? null : player.option(key);
    }

    @Override
    public void discovered(String permission) {
        this.plugin.getPermissionRegistry().insert(permission);
    }

    @Override
    public boolean claim(Object player, String[] args) {
        return this.plugin.getCommandPermissions().forbidsClaim(player, args);
    }

    @Override
    public boolean typed(Object source, String line) {
        return this.plugin.getEarlyCommands().typed(source, line);
    }

    @Override
    public boolean queued(Object source, String line) {
        return this.plugin.getEarlyCommands().queued(source, line);
    }

    // provide information about the plugin

    @Override
    public String getVersion() {
        Properties properties = new Properties();
        try (InputStream in = getResourceStream("sugarperms-version.properties")) {
            properties.load(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return properties.getProperty("version");
    }

    @Override
    public Instant getStartupTime() {
        return this.startTime;
    }

    // provide information about the platform

    @Override
    public Platform.Type getType() {
        return Hooks.mods().isForge() ? Platform.Type.FORGE : Platform.Type.FABRIC;
    }

    @Override
    public String getServerBrand() {
        return Hooks.mods().loaderName();
    }

    @Override
    public String getServerVersion() {
        return Hooks.mods().gameVersion();
    }

    @Override
    public Path getDataDirectory() {
        return Paths.get("config", "luckperms").toAbsolutePath();
    }

    // players

    public Map<UUID, ModsPlayer> getOnline() {
        return this.online;
    }

    /** Also finds the owner of a "fake" player, which some mods create with the owner's profile. */
    public ModsPlayer getPlayer(Object entity) {
        return this.online.get(this.game.id(this.game.profile(entity)));
    }

    @Override
    public Optional<ModsPlayer> getPlayer(UUID uniqueId) {
        return Optional.ofNullable(this.online.get(uniqueId));
    }

    @Override
    public Optional<UUID> lookupUniqueId(String username) {
        Optional<UUID> online = this.online.values().stream().filter(p -> p.getName().equalsIgnoreCase(username)).map(ModsPlayer::getUniqueId).findFirst();
        return online.isPresent() ? online : Optional.ofNullable(this.game.idFromName(username));
    }

    @Override
    public Optional<String> lookupUsername(UUID uniqueId) {
        return getPlayer(uniqueId).map(ModsPlayer::getName);
    }

    @Override
    public int getPlayerCount() {
        return this.online.size();
    }

    @Override
    public Collection<String> getPlayerList() {
        return this.online.values().stream().map(ModsPlayer::getName).collect(Collectors.toList());
    }

    @Override
    public Collection<UUID> getOnlinePlayers() {
        return ImmutableList.copyOf(this.online.keySet());
    }

    @Override
    public boolean isPlayerOnline(UUID uniqueId) {
        return this.online.containsKey(uniqueId);
    }
}
