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
import me.lucko.luckperms.common.locale.TranslationManager;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.sender.SenderFactory;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.luckperms.api.util.Tristate;

import java.util.Locale;
import java.util.UUID;

/** Senders are the game's own objects. Commands run by /execute and the like belong to the player behind them. */
public class ModsSenderFactory extends SenderFactory<ModsPlugin, Object> {
    // 16 colours, and hover texts as they were before Minecraft 1.16
    private static final GsonComponentSerializer SERIALIZER = GsonComponentSerializer.builder().downsampleColors().emitLegacyHoverEvent().build();

    private final Game game;

    public ModsSenderFactory(ModsPlugin plugin) {
        super(plugin);
        this.game = plugin.getBootstrap().getGame();
    }

    static String json(Component message) {
        return SERIALIZER.serialize(message);
    }

    private ModsPlayer player(Object source) {
        Object entity = this.game.playerBehind(source);
        return entity == null ? null : getPlugin().getBootstrap().getPlayer(entity);
    }

    @Override
    protected String getName(Object source) {
        ModsPlayer player = player(source);
        if (player != null) {
            return player.getName();
        }
        return isConsole(source) ? Sender.CONSOLE_NAME : this.game.sourceName(source);
    }

    @Override
    protected UUID getUniqueId(Object source) {
        ModsPlayer player = player(source);
        return player != null ? player.getUniqueId() : Sender.CONSOLE_UUID;
    }

    @Override
    protected void sendMessage(Object source, Component message) {
        ModsPlayer player = player(source);
        if (player == null) {
            this.game.send(source, json(TranslationManager.render(message)));
            return;
        }
        String language = this.game.locale(player.getEntity());
        Locale locale = language == null ? null : TranslationManager.parseLocale(language);
        String json = json(TranslationManager.render(message, locale));
        getPlugin().getBootstrap().getScheduler().executeSync(() -> this.game.send(player.getEntity(), json));
    }

    /** The chat of 1.7 has no line breaks. */
    @Override
    protected boolean shouldSplitNewlines(Object source) {
        return true;
    }

    @Override
    protected Tristate getPermissionValue(Object source, String node) {
        ModsPlayer player = player(source);
        return player != null ? player.check(node) : Tristate.UNDEFINED;
    }

    @Override
    protected boolean hasPermission(Object source, String node) {
        return getPermissionValue(source, node).asBoolean();
    }

    @Override
    protected void performCommand(Object source, String command) {
        this.game.run(source, command);
    }

    @Override
    protected boolean isConsole(Object source) {
        return this.game.isConsole(source);
    }
}
