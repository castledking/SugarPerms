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

import codes.castled.sugarperms.mods.EarlyGame;
import me.lucko.luckperms.common.api.LuckPermsApiProvider;
import me.lucko.luckperms.common.calculator.CalculatorFactory;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.config.generic.adapter.ConfigurationAdapter;
import me.lucko.luckperms.common.dependencies.Dependency;
import me.lucko.luckperms.common.event.AbstractEventBus;
import me.lucko.luckperms.common.event.listeners.AbstractAutoOpListener;
import me.lucko.luckperms.common.event.listeners.AbstractCommandListUpdater;
import me.lucko.luckperms.common.messaging.MessagingFactory;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.model.manager.group.StandardGroupManager;
import me.lucko.luckperms.common.model.manager.track.StandardTrackManager;
import me.lucko.luckperms.common.model.manager.user.StandardUserManager;
import me.lucko.luckperms.common.plugin.AbstractLuckPermsPlugin;
import me.lucko.luckperms.common.sender.Sender;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.query.QueryOptions;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** LuckPerms implementation for servers with Forge, Fabric or Quilt before Minecraft 1.13. */
public class ModsPlugin extends AbstractLuckPermsPlugin {
    private final ModsBootstrap bootstrap;

    private ModsSenderFactory senderFactory;
    private ModsConnectionListener connectionListener;
    private ModsCommandExecutor commandManager;
    private ModsCommandPermissions commandPermissions;
    private ModsEarlyCommands earlyCommands;
    private StandardUserManager userManager;
    private StandardGroupManager groupManager;
    private StandardTrackManager trackManager;
    private ModsContextManager contextManager;

    public ModsPlugin(ModsBootstrap bootstrap) {
        this.bootstrap = bootstrap;
    }

    @Override
    public ModsBootstrap getBootstrap() {
        return this.bootstrap;
    }

    @Override
    protected void setupSenderFactory() {
        this.senderFactory = new ModsSenderFactory(this);
    }

    @Override
    protected Set<Dependency> getGlobalDependencies() {
        Set<Dependency> dependencies = super.getGlobalDependencies();
        dependencies.add(Dependency.CONFIGURATE_CORE);
        dependencies.add(Dependency.CONFIGURATE_HOCON);
        dependencies.add(Dependency.HOCON_CONFIG);
        return dependencies;
    }

    @Override
    protected ConfigurationAdapter provideConfigurationAdapter() {
        return new ModsConfigAdapter(this, resolveConfig("luckperms.conf"));
    }

    @Override
    protected void registerPlatformListeners() {
        this.connectionListener = new ModsConnectionListener(this);
        try {
            this.commandPermissions = new ModsCommandPermissions(this);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to read commands.properties", e);
        }
        if (this.bootstrap.getGame() instanceof EarlyGame) {
            this.earlyCommands = new ModsEarlyCommands(this, (EarlyGame) this.bootstrap.getGame());
        }
    }

    @Override
    protected MessagingFactory<?> provideMessagingFactory() {
        return new MessagingFactory<>(this);
    }

    @Override
    protected void registerCommands() {
        this.commandManager = new ModsCommandExecutor(this);
        this.commandManager.register();
    }

    @Override
    protected void setupManagers() {
        this.userManager = new StandardUserManager(this);
        this.groupManager = new StandardGroupManager(this);
        this.trackManager = new StandardTrackManager(this);
    }

    @Override
    protected CalculatorFactory provideCalculatorFactory() {
        return new ModsCalculatorFactory(this);
    }

    @Override
    protected void setupContextManager() {
        this.contextManager = new ModsContextManager(this);
        this.contextManager.registerCalculator(new ModsPlayerCalculator(this, getConfiguration().get(ConfigKeys.DISABLED_CONTEXTS)));
    }

    @Override
    protected void setupPlatformHooks() {
    }

    @Override
    protected AbstractEventBus<?> provideEventBus(LuckPermsApiProvider apiProvider) {
        return new ModsEventBus(this, apiProvider);
    }

    @Override
    protected void registerApiOnPlatform(LuckPerms api) {
    }

    @Override
    protected void performFinalSetup() {
        if (getConfiguration().get(ConfigKeys.AUTO_OP)) {
            getApiProvider().getEventBus().subscribe(new AutoOpListener());
        }
        if (this.earlyCommands != null && getConfiguration().get(ConfigKeys.UPDATE_CLIENT_COMMAND_LIST)) {
            getApiProvider().getEventBus().subscribe(new CommandListUpdater((EarlyGame) this.bootstrap.getGame()));
        }
    }

    @Override
    public Optional<QueryOptions> getQueryOptionsForUser(User user) {
        return this.bootstrap.getPlayer(user.getUniqueId()).map(player -> this.contextManager.getQueryOptions(player));
    }

    @Override
    public Stream<Sender> getOnlineSenders() {
        return Stream.concat(
                Stream.of(getConsoleSender()),
                this.bootstrap.getOnline().values().stream().map(player -> this.senderFactory.wrap(player.getEntity()))
        );
    }

    @Override
    public Sender getConsoleSender() {
        return this.senderFactory.wrap(this.bootstrap.getGame().server());
    }

    public ModsSenderFactory getSenderFactory() {
        return this.senderFactory;
    }

    public ModsCommandPermissions getCommandPermissions() {
        return this.commandPermissions;
    }

    /** Null since Minecraft 1.3 */
    ModsEarlyCommands getEarlyCommands() {
        return this.earlyCommands;
    }

    @Override
    public ModsConnectionListener getConnectionListener() {
        return this.connectionListener;
    }

    @Override
    public ModsCommandExecutor getCommandManager() {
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
    public ModsContextManager getContextManager() {
        return this.contextManager;
    }

    /** Only for a mod that players can have as well, see {@link EarlyGame#updateCommands}. */
    private final class CommandListUpdater extends AbstractCommandListUpdater<ModsPlugin, ModsPlayer> {
        private final EarlyGame game;

        private CommandListUpdater(EarlyGame game) {
            super(ModsPlugin.this, ModsPlayer.class);
            this.game = game;
        }

        @Override
        protected boolean isServerAvailable() {
            return !this.plugin.getBootstrap().isServerStopping();
        }

        @Override
        protected UUID getUniqueId(ModsPlayer player) {
            return player.getUniqueId();
        }

        @Override
        protected void sendCommandListUpdate(UUID uniqueId) {
            this.plugin.getBootstrap().getScheduler().executeSync(() ->
                    this.plugin.getBootstrap().getPlayer(uniqueId).ifPresent(player -> this.game.updateCommands(player.getEntity())));
        }
    }

    private final class AutoOpListener extends AbstractAutoOpListener<ModsPlugin, ModsPlayer> {
        private AutoOpListener() {
            super(ModsPlugin.this, ModsPlugin.this.contextManager, ModsPlayer.class);
        }

        @Override
        protected boolean isServerAvailable() {
            return !this.plugin.getBootstrap().isServerStopping();
        }

        @Override
        protected UUID getUniqueId(ModsPlayer player) {
            return player.getUniqueId();
        }

        @Override
        protected void setOp(ModsPlayer player, boolean value, boolean callerIsSync) {
            if (callerIsSync) {
                player.setOp(value);
            } else {
                this.plugin.getBootstrap().getScheduler().executeSync(() -> player.setOp(value));
            }
        }
    }
}
