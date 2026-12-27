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

import codes.castled.sugarperms.LegacyIdentity;
import me.lucko.luckperms.bukkit.calculator.BukkitCalculatorFactory;
import me.lucko.luckperms.bukkit.context.BetaPlayerCalculator;
import me.lucko.luckperms.bukkit.context.BukkitContextManager;
import me.lucko.luckperms.bukkit.inject.permissible.LuckPermsPermissible;
import me.lucko.luckperms.bukkit.inject.permissible.PermissibleInjector;
import me.lucko.luckperms.bukkit.inject.server.InjectorDefaultsMap;
import me.lucko.luckperms.bukkit.inject.server.InjectorPermissionMap;
import me.lucko.luckperms.bukkit.inject.server.InjectorSubscriptionMap;
import me.lucko.luckperms.bukkit.inject.server.LuckPermsDefaultsMap;
import me.lucko.luckperms.bukkit.inject.server.LuckPermsPermissionMap;
import me.lucko.luckperms.bukkit.inject.server.LuckPermsSubscriptionMap;
import me.lucko.luckperms.common.api.LuckPermsApiProvider;
import me.lucko.luckperms.common.backup.oldplugin.OldPluginImport;
import me.lucko.luckperms.common.cacheddata.result.TristateResult;
import me.lucko.luckperms.common.calculator.CalculatorFactory;
import me.lucko.luckperms.common.command.access.CommandPermission;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.config.generic.adapter.ConfigurationAdapter;
import me.lucko.luckperms.common.dependencies.Dependency;
import me.lucko.luckperms.common.event.AbstractEventBus;
import me.lucko.luckperms.common.event.listeners.AbstractAutoOpListener;
import me.lucko.luckperms.common.locale.Message;
import me.lucko.luckperms.common.messaging.MessagingFactory;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.model.manager.group.StandardGroupManager;
import me.lucko.luckperms.common.model.manager.track.StandardTrackManager;
import me.lucko.luckperms.common.model.manager.user.StandardUserManager;
import me.lucko.luckperms.common.plugin.AbstractLuckPermsPlugin;
import me.lucko.luckperms.common.plugin.util.AbstractConnectionListener;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.verbose.event.CheckOrigin;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.util.Tristate;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * LuckPerms implementation for the Bukkit API of Beta 1.7.3.
 *
 * <p>Named like the modern one, because the permission classes compiled from there refer to it.</p>
 */
public class LPBukkitPlugin extends AbstractLuckPermsPlugin {
    private static final Pattern OP_COMMAND = Pattern.compile("^/?(deop|op)( .*)?$");

    private final LPBukkitBootstrap bootstrap;

    private BetaEvents events;
    private BetaIdentity identity;
    private ConfigurationAdapter configurationAdapter;
    private BetaSenderFactory senderFactory;
    private BetaConnectionListener connectionListener;
    private BetaCommandExecutor commandManager;
    private SyntheticCommands syntheticCommands;
    private StandardUserManager userManager;
    private StandardGroupManager groupManager;
    private StandardTrackManager trackManager;
    private BukkitContextManager contextManager;
    private LuckPermsSubscriptionMap subscriptionMap;
    private LuckPermsPermissionMap permissionMap;
    private LuckPermsDefaultsMap defaultPermissionMap;

    public LPBukkitPlugin(LPBukkitBootstrap bootstrap) {
        this.bootstrap = bootstrap;
    }

    @Override
    public LPBukkitBootstrap getBootstrap() {
        return this.bootstrap;
    }

    public JavaPlugin getLoader() {
        return this.bootstrap.getLoader();
    }

    public BetaEvents getEvents() {
        if (this.events == null) {
            this.events = new BetaEvents(this.bootstrap);
        }
        return this.events;
    }

    public BetaIdentity getIdentity() {
        return this.identity;
    }

    @Override
    protected void setupSenderFactory() {
        this.senderFactory = new BetaSenderFactory(this);
    }

    @Override
    protected Set<Dependency> getGlobalDependencies() {
        Set<Dependency> dependencies = super.getGlobalDependencies();
        dependencies.add(Dependency.CONFIGURATE_CORE);
        dependencies.add(Dependency.CONFIGURATE_YAML);
        dependencies.add(Dependency.SNAKEYAML);
        return dependencies;
    }

    @Override
    protected ConfigurationAdapter provideConfigurationAdapter() {
        this.configurationAdapter = new BetaConfigAdapter(this, resolveConfig("config.yml"));
        return this.configurationAdapter;
    }

    @Override
    protected void registerPlatformListeners() {
        LegacyIdentity.Mode mode = LegacyIdentity.Mode.parse(this.configurationAdapter.getString("legacy-identity", "auto"));
        this.identity = new BetaIdentity(this.bootstrap, mode);
        if (mode == LegacyIdentity.Mode.AUTO && !this.bootstrap.getServer().getOnlineMode()) {
            getLogger().warn("This server doesn't verify logins, so permissions belong to names, not accounts. " +
                    "Don't share this database with a server that does.");
        }
        for (Plugin other : this.bootstrap.getServer().getPluginManager().getPlugins()) {
            String description = other.getDescription().getDescription();
            if (other.getDescription().getName().equals("Permissions") && (description == null || !description.startsWith("SugarPerms"))) {
                getLogger().warn("The old Permissions plugin is installed, so plugins that ask it don't follow SugarPerms. " +
                        "Replace its jar with the PermissionsBridge-Beta jar of SugarPerms.");
            }
        }

        this.connectionListener = new BetaConnectionListener(this);
        this.connectionListener.register();

        getEvents().on(Event.Type.PLAYER_COMMAND_PREPROCESS, Event.Priority.Normal, PlayerCommandPreprocessEvent.class, e -> {
            if (isBlockedOpCommand(e.getPlayer(), e.getMessage())) {
                e.setCancelled(true);
            }
        });
        getEvents().on(Event.Type.SERVER_COMMAND, Event.Priority.Normal, ServerCommandEvent.class, e -> {
            if (isBlockedOpCommand(this.bootstrap.getConsole(), e.getCommand())) {
                e.setCommand(""); // this event can't be cancelled
            }
        });
        getEvents().on(Event.Type.BLOCK_PLACE, Event.Priority.High, BlockPlaceEvent.class, e -> {
            if (mayNotBuild(e.getPlayer())) {
                e.setBuild(false);
            }
        });
        getEvents().on(Event.Type.BLOCK_BREAK, Event.Priority.High, BlockBreakEvent.class, e -> {
            if (mayNotBuild(e.getPlayer())) {
                e.setCancelled(true);
            }
        });
    }

    /** The old Permissions plugin protected all blocks from some groups. Only set by an import of its files. */
    private boolean mayNotBuild(Player player) {
        User user = player == null ? null : getUserManager().getIfLoaded(this.contextManager.getUniqueId(player));
        if (user == null) {
            return false;
        }
        TristateResult result = user.getCachedData().getPermissionData(this.contextManager.getQueryOptions(player))
                .checkPermission(OldPluginImport.BUILD, CheckOrigin.INTERNAL);
        // a denied * is not about this
        return result.result() == Tristate.FALSE && result.node() != null && result.node().getKey().equals(OldPluginImport.BUILD);
    }

    private boolean isBlockedOpCommand(CommandSender sender, String command) {
        if (getConfiguration().get(ConfigKeys.OPS_ENABLED) || !OP_COMMAND.matcher(command.toLowerCase(Locale.ROOT)).matches()) {
            return false;
        }
        Message.OP_DISABLED.send(getSenderFactory().wrap(sender));
        return true;
    }

    @Override
    protected MessagingFactory<?> provideMessagingFactory() {
        return new MessagingFactory<>(this);
    }

    @Override
    protected void registerCommands() {
        PluginCommand command = getLoader().getCommand("luckperms");
        if (command == null) {
            getLogger().severe("Unable to register /luckperms command with the server");
            return;
        }
        this.commandManager = new BetaCommandExecutor(this);
        command.setExecutor(this.commandManager);
    }

    @Override
    protected void setupManagers() {
        this.userManager = new StandardUserManager(this);
        this.groupManager = new StandardGroupManager(this);
        this.trackManager = new StandardTrackManager(this);
    }

    @Override
    protected CalculatorFactory provideCalculatorFactory() {
        return new BukkitCalculatorFactory(this);
    }

    @Override
    protected void setupContextManager() {
        this.contextManager = new BukkitContextManager(this);
        this.contextManager.registerCalculator(new BetaPlayerCalculator(this, getConfiguration().get(ConfigKeys.DISABLED_CONTEXTS)));
    }

    @Override
    protected void setupPlatformHooks() {
        Runnable[] injectors = new Runnable[]{
                new InjectorSubscriptionMap(this)::inject,
                new InjectorPermissionMap(this)::inject,
                new InjectorDefaultsMap(this)::inject
        };
        for (Runnable injector : injectors) {
            injector.run();
            // again after all plugins have loaded, in case one of them replaced the plugin manager
            this.bootstrap.getScheduler().executeSync(injector);
        }
    }

    @Override
    protected AbstractEventBus<?> provideEventBus(LuckPermsApiProvider apiProvider) {
        return new BetaEventBus(this, apiProvider);
    }

    @Override
    protected void registerApiOnPlatform(LuckPerms api) {
        this.bootstrap.getServer().getServicesManager().register(LuckPerms.class, api, getLoader(), ServicePriority.Normal);
    }

    @Override
    protected void performFinalSetup() {
        PluginManager pluginManager = this.bootstrap.getServer().getPluginManager();
        PermissionDefault permDefault = getConfiguration().get(ConfigKeys.COMMANDS_ALLOW_OP) ? PermissionDefault.OP : PermissionDefault.FALSE;
        for (CommandPermission permission : CommandPermission.values()) {
            Permission bukkitPermission = new Permission(permission.getPermission(), permDefault);
            pluginManager.removePermission(bukkitPermission);
            pluginManager.addPermission(bukkitPermission);
        }

        if (getConfiguration().get(ConfigKeys.AUTO_OP)) {
            getApiProvider().getEventBus().subscribe(new AutoOpListener());
        }

        try {
            this.syntheticCommands = new SyntheticCommands(this);
            this.syntheticCommands.register();
        } catch (IOException e) {
            getLogger().severe("Commands without a permission are not managed, because commands.properties can't be read", e);
        }

        // Load any online users (in the case of a reload)
        for (Player player : this.bootstrap.getServer().getOnlinePlayers()) {
            UUID uniqueId = this.identity.of(player);
            this.bootstrap.addOnline(uniqueId, player);
            this.bootstrap.getScheduler().executeAsync(() -> {
                try {
                    User user = this.connectionListener.loadUser(uniqueId, player.getName());
                    this.bootstrap.getScheduler().executeSync(() -> {
                        try {
                            PermissibleInjector.inject(player, new LuckPermsPermissible(player, user, this));
                        } catch (Throwable t) {
                            getLogger().severe("Exception thrown when setting up permissions for " + uniqueId + " - " + player.getName(), t);
                        }
                    });
                } catch (Exception e) {
                    getLogger().severe("Exception occurred whilst loading data for " + uniqueId + " - " + player.getName(), e);
                }
            });
        }
    }

    @Override
    protected void removePlatformHooks() {
        if (this.syntheticCommands != null) {
            this.syntheticCommands.unregister();
        }

        for (Player player : this.bootstrap.getPlayers()) {
            UUID uniqueId = this.contextManager.getUniqueId(player);
            try {
                PermissibleInjector.uninject(player, false);
            } catch (Exception e) {
                getLogger().severe("Exception thrown when unloading permissions from " + uniqueId + " - " + player.getName(), e);
            }
            if (getConfiguration().get(ConfigKeys.AUTO_OP)) {
                player.setOp(false);
            }
            User user = getUserManager().getIfLoaded(uniqueId);
            if (user != null) {
                user.getCachedData().invalidate();
                getUserManager().unload(uniqueId);
            }
        }

        new InjectorSubscriptionMap(this).uninject();
        new InjectorPermissionMap(this).uninject();
        new InjectorDefaultsMap(this).uninject();
    }

    @Override
    public Optional<QueryOptions> getQueryOptionsForUser(User user) {
        return this.bootstrap.getPlayer(user.getUniqueId()).map(player -> this.contextManager.getQueryOptions(player));
    }

    @Override
    public Stream<Sender> getOnlineSenders() {
        return Stream.concat(
                Stream.of(getConsoleSender()),
                this.bootstrap.getPlayers().stream().map(p -> getSenderFactory().wrap(p))
        );
    }

    @Override
    public Sender getConsoleSender() {
        return getSenderFactory().wrap(this.bootstrap.getConsole());
    }

    public BetaSenderFactory getSenderFactory() {
        return this.senderFactory;
    }

    @Override
    public AbstractConnectionListener getConnectionListener() {
        return this.connectionListener;
    }

    @Override
    public BetaCommandExecutor getCommandManager() {
        return this.commandManager;
    }

    @Override
    public StandardUserManager getUserManager() {
        return this.userManager;
    }

    @Override
    public StandardGroupManager getGroupManager() {
        return this.groupManager;
    }

    @Override
    public StandardTrackManager getTrackManager() {
        return this.trackManager;
    }

    @Override
    public BukkitContextManager getContextManager() {
        return this.contextManager;
    }

    public LuckPermsSubscriptionMap getSubscriptionMap() {
        return this.subscriptionMap;
    }

    public void setSubscriptionMap(LuckPermsSubscriptionMap subscriptionMap) {
        this.subscriptionMap = subscriptionMap;
    }

    public LuckPermsPermissionMap getPermissionMap() {
        return this.permissionMap;
    }

    public void setPermissionMap(LuckPermsPermissionMap permissionMap) {
        this.permissionMap = permissionMap;
    }

    public LuckPermsDefaultsMap getDefaultPermissionMap() {
        return this.defaultPermissionMap;
    }

    public void setDefaultPermissionMap(LuckPermsDefaultsMap defaultPermissionMap) {
        this.defaultPermissionMap = defaultPermissionMap;
    }

    private final class AutoOpListener extends AbstractAutoOpListener<LPBukkitPlugin, Player> {
        private AutoOpListener() {
            super(LPBukkitPlugin.this, LPBukkitPlugin.this.contextManager, Player.class);
        }

        @Override
        protected boolean isServerAvailable() {
            return !this.plugin.getBootstrap().isServerStopping();
        }

        @Override
        protected UUID getUniqueId(Player player) {
            return this.plugin.getContextManager().getUniqueId(player);
        }

        @Override
        protected void setOp(Player player, boolean value, boolean callerIsSync) {
            if (callerIsSync) {
                player.setOp(value);
            } else {
                this.plugin.getBootstrap().getScheduler().executeSync(() -> player.setOp(value));
            }
        }
    }
}
