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

import codes.castled.sugarperms.BetaText;
import codes.castled.sugarperms.ShortText;
import codes.castled.sugarperms.mods.EarlyGame;
import codes.castled.sugarperms.mods.Game;
import me.lucko.luckperms.common.locale.TranslationManager;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.sender.SenderFactory;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.json.JSONOptions;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.util.Tristate;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Senders are the game's own objects. Commands run by /execute and the like belong to the player behind them. */
public class ModsSenderFactory extends SenderFactory<ModsPlugin, Object> {
    // 16 colours, and texts to click or hover as they were in the first versions with them
    private static final GsonComponentSerializer SERIALIZER = GsonComponentSerializer.builder().options(JSONOptions.byDataVersion().at(0)).build();
    /** The game cuts off everything after 119 characters before 1.6, and up to 1.2.5 it adds two of its own. */
    static final int LONGEST_LINE = 117;

    private final Game game;
    private final boolean firstClients;

    public ModsSenderFactory(ModsPlugin plugin) {
        super(plugin);
        this.game = plugin.getBootstrap().getGame();
        this.firstClients = plugin.getBootstrap().getServerVersion().startsWith("1.0."); // Beta 1.7.3 is 1.0.0-beta.7.3
    }

    static String json(Component message) {
        return SERIALIZER.serialize(message);
    }

    /** One line in the form this version of the game takes, or more than one if it's too long. */
    private List<String> lines(Component message, boolean toPlayer) {
        if (this.game.chat() == Game.Chat.COMPONENTS) {
            return Collections.singletonList(json(message));
        }
        if (!toPlayer) {
            return Collections.singletonList(PlainTextComponentSerializer.plainText().serialize(message));
        }
        String text = LegacyComponentSerializer.legacySection().serialize(message);
        if (this.game instanceof EarlyGame) {
            // Bold and the like came later. Up to 1.0 there are only as many characters as in Beta.
            text = this.firstClients ? BetaText.line(text) : BetaText.colours(text);
        }
        return this.game.chat() == Game.Chat.SHORT ? ShortText.split(text, LONGEST_LINE) : Collections.singletonList(text);
    }

    private void send(Object source, List<String> lines) {
        for (String line : lines) {
            this.game.send(source, line);
        }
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
            send(source, lines(TranslationManager.render(message), false));
            return;
        }
        String language = this.game.locale(player.getEntity());
        Locale locale = language == null ? null : TranslationManager.parseLocale(language);
        List<String> lines = lines(TranslationManager.render(message, locale), true);
        getPlugin().getBootstrap().getScheduler().executeSync(() -> send(player.getEntity(), lines));
    }

    /** Up to 1.7, the chat has no line breaks. */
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
