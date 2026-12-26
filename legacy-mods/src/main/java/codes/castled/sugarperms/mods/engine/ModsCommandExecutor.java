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

import codes.castled.sugarperms.ShortText;
import codes.castled.sugarperms.mods.Game;
import com.google.common.collect.ImmutableList;
import me.lucko.luckperms.common.command.CommandManager;
import me.lucko.luckperms.common.command.utils.ArgumentTokenizer;
import me.lucko.luckperms.common.sender.Sender;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class ModsCommandExecutor extends CommandManager implements Game.Body {
    private static final String NAME = "luckperms";
    private static final List<String> ALIASES = ImmutableList.of("lp", "perm", "perms", "permission", "permissions");
    private static final int REMOTE_SECONDS = 5;

    private final ModsPlugin plugin;
    private Object command;

    public ModsCommandExecutor(ModsPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
    }

    void register() {
        this.command = this.plugin.getBootstrap().getGame().register(NAME, ALIASES, this);
    }

    boolean hasName(String name) {
        return name.equals(NAME) || ALIASES.contains(name);
    }

    /** If this is the /luckperms command itself, which checks more than one permission. */
    boolean isOwn(Object command) {
        return command == this.command;
    }

    @Override
    public void run(Object source, String[] args) {
        Sender sender = this.plugin.getSenderFactory().wrap(source);
        CompletableFuture<Void> done = executeCommand(sender, "lp", ArgumentTokenizer.EXECUTE.tokenizeInput(args));
        if (sender.isConsole() && source != this.plugin.getBootstrap().getGame().server()) {
            // A remote console only gets what is said before this returns.
            try {
                done.get(REMOTE_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException | ExecutionException e) {
                // the rest is missing from the reply, but still happens
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public List<String> suggest(Object source, String[] args) {
        List<String> found = tabCompleteCommand(this.plugin.getSenderFactory().wrap(source), ArgumentTokenizer.TAB_COMPLETE.tokenizeInput(args));
        // Before 1.6, a longer answer disconnects the player.
        return this.plugin.getBootstrap().getGame().chat() == Game.Chat.SHORT ? ShortText.fitting(found, ModsSenderFactory.LONGEST_LINE) : found;
    }

    @Override
    public boolean canUse(Object source) {
        Sender sender = this.plugin.getSenderFactory().wrap(source);
        return sender.isConsole() || hasPermissionForAny(sender);
    }
}
