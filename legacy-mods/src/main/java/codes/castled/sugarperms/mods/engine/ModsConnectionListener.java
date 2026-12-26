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
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.locale.Message;
import me.lucko.luckperms.common.locale.TranslationManager;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.plugin.util.AbstractConnectionListener;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Loads a player's data before they join, without holding up the server. */
public class ModsConnectionListener extends AbstractConnectionListener {
    private final ModsPlugin plugin;
    private final Game game;
    private final Map<Object, Login> logins = new WeakHashMap<>(); // server thread only

    private enum State { LOADING, READY, FAILED, REFUSED }

    private static final class Login {
        private volatile State state = State.LOADING;
    }

    public ModsConnectionListener(ModsPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
        this.game = plugin.getBootstrap().getGame();
    }

    /**
     * The game would let this player in now. It asks again in the next tick as long as it is told to
     * wait, and gives up after half a minute.
     */
    boolean login(Object handler) {
        Login login = this.logins.get(handler);
        if (login == null) {
            Object profile = this.game.loginProfile(handler);
            UUID uniqueId = this.game.id(profile);
            String name = this.game.name(profile);
            Login started = new Login();
            this.logins.put(handler, started);
            this.plugin.getBootstrap().getScheduler().executeAsync(() -> load(started, uniqueId, name));
            return true;
        }
        if (login.state == State.FAILED) {
            login.state = State.REFUSED;
            Component reason = TranslationManager.render(Message.LOADING_DATABASE_ERROR.build());
            this.game.refuse(handler, ModsSenderFactory.json(reason), PlainTextComponentSerializer.plainText().serialize(reason));
        }
        return login.state != State.READY;
    }

    private void load(Login login, UUID uniqueId, String name) {
        if (this.plugin.getConfiguration().get(ConfigKeys.DEBUG_LOGINS)) {
            this.plugin.getLogger().info("Processing pre-login for " + uniqueId + " - " + name);
        }
        try {
            User user = loadUser(uniqueId, name);
            recordConnection(uniqueId);
            this.plugin.getEventDispatcher().dispatchPlayerLoginProcess(uniqueId, name, user);
            login.state = State.READY;
        } catch (Exception e) {
            this.plugin.getLogger().severe("Exception occurred whilst loading data for " + uniqueId + " - " + name, e);
            this.plugin.getEventDispatcher().dispatchPlayerLoginProcess(uniqueId, name, null);
            login.state = State.FAILED;
        }
    }

    void join(Object entity) {
        Object profile = this.game.profile(entity);
        ModsPlayer player = new ModsPlayer(this.game, this.game.id(profile), this.game.name(profile), entity);
        if (this.plugin.getConfiguration().get(ConfigKeys.DEBUG_LOGINS)) {
            this.plugin.getLogger().info("Processing login for " + player.getUniqueId() + " - " + player.getName());
        }
        handleLoggedIn(player.getUniqueId());
        this.plugin.getBootstrap().getOnline().put(player.getUniqueId(), player);

        User user = this.plugin.getUserManager().getIfLoaded(player.getUniqueId());
        if (user != null) {
            ready(player, user);
            return;
        }
        // Put into the game by another mod, without a login. Has no permissions until this is done.
        this.plugin.getBootstrap().getScheduler().executeAsync(() -> {
            User loaded = loadUser(player.getUniqueId(), player.getName());
            this.plugin.getBootstrap().getScheduler().executeSync(() -> ready(player, loaded));
        });
    }

    private void ready(ModsPlayer player, User user) {
        player.setUser(user, this.plugin.getContextManager());
        this.plugin.getContextManager().signalContextUpdate(player);
    }

    void quit(Object entity) {
        ModsPlayer player = this.plugin.getBootstrap().getPlayer(entity);
        // If the same account joins again, the first one leaves after the second has joined.
        if (player != null && player.getEntity() == entity) {
            this.plugin.getBootstrap().getOnline().remove(player.getUniqueId(), player);
            handleDisconnect(player.getUniqueId());
        }
    }
}
