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

import codes.castled.sugarperms.mods.EarlyCommand;
import codes.castled.sugarperms.mods.EarlyGame;
import codes.castled.sugarperms.mods.RetroCommands;
import me.lucko.luckperms.common.locale.Message;
import me.lucko.luckperms.common.sender.Sender;

import java.util.Locale;

/** What is typed on Minecraft up to 1.2.5, where a mod can't register a command. */
final class ModsEarlyCommands {
    private final ModsPlugin plugin;
    private final EarlyGame game;

    ModsEarlyCommands(ModsPlugin plugin, EarlyGame game) {
        this.plugin = plugin;
        this.game = game;
    }

    /**
     * A player typed this, without the slash.
     *
     * @return true if the game has nothing left to do
     */
    boolean typed(Object source, String line) {
        if (own(source, line)) {
            return true;
        }
        RetroCommands retro = this.game.retro();
        if (retro != null && retro.isTree()) {
            return false; // it asks by itself
        }
        EarlyCommand command = retro == null ? this.game.command(line, true) : retro.command(line);
        if (command == null && retro == null) {
            command = this.game.command(line, false);
        }
        Boolean allowed = command == null ? null : this.plugin.getCommandPermissions().canUse(command, source);
        if (allowed == null) {
            return false;
        }
        if (!allowed) {
            refuse(source, command);
            return true;
        }
        Object player = this.game.playerBehind(source);
        if (command.isForEveryone() || this.game.isOp(player)) {
            return false;
        }
        // The game would refuse. For operators, it does and says the same.
        this.plugin.getLogger().info(this.plugin.getSenderFactory().wrap(source).getName() + " issued server command: " + line);
        this.game.run(source, line);
        return true;
    }

    /** The game would run this now. It comes from the console, or from a player who may use it unless another mod sent it. */
    boolean queued(Object source, String line) {
        if (own(source, line)) {
            return true;
        }
        RetroCommands retro = this.game.retro();
        EarlyCommand command = retro == null ? this.game.command(line, false) : retro.command(line);
        if (command == null || !Boolean.FALSE.equals(this.plugin.getCommandPermissions().canUse(command, source))) {
            return false;
        }
        refuse(source, command);
        return true;
    }

    private boolean own(Object source, String line) {
        String[] words = line.trim().split(" ");
        if (!this.plugin.getCommandManager().hasName(words[0].toLowerCase(Locale.ROOT))) {
            return false;
        }
        String[] args = new String[words.length - 1];
        System.arraycopy(words, 1, args, 0, args.length);
        this.plugin.getCommandManager().run(source, args);
        return true;
    }

    private void refuse(Object source, EarlyCommand command) {
        Sender sender = this.plugin.getSenderFactory().wrap(source);
        if (sender.isConsole()) {
            Message.OP_DISABLED.send(sender); // the only thing that is ever refused there
        } else {
            Message.COMMAND_NO_PERMISSION.send(sender);
        }
    }
}
