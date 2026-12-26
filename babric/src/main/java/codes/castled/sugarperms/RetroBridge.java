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

package codes.castled.sugarperms;

import com.mojang.brigadier.tree.CommandNode;
import com.periut.retroapi.commands.*;
import me.lucko.fabric.api.permissions.v0.Permissions;

import java.lang.reflect.Method;
import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import static com.periut.retroapi.commands.RetroCommandManager.literal;

public final class RetroBridge {
    // Babric and Ornithe have different descriptors for the returned player.
    private static final Method GET_PLAYER;
    private static final Method FOR_PLAYER;
    static {
        try {
            GET_PLAYER = RetroCommandSource.class.getMethod("getPlayer");
            FOR_PLAYER = Arrays.stream(ServerCommandSources.class.getMethods())
                    .filter(m -> m.getName().equals("forPlayer") && m.getParameterCount() == 1)
                    .findFirst().orElseThrow();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static boolean allowed(CommandNode<?> node, RetroCommandSource source) {
        RetroCommandManager manager = RetroCommandManager.getInstance();
        if (manager == null || manager.getDispatcher().getRoot().getChild(node.getName()) != node) return true;
        // Only adapt direct redirects to registered roots. The native predicate ran first.
        var canonical = node.getRedirect() == null ? node : node.getRedirect();
        if (manager.getDispatcher().getRoot().getChild(canonical.getName()) != canonical) return true;
        if (canonical != node && !manager.getDispatcher().getRoot().getChild(canonical.getName())
                .getRequirement().test(source)) return false;
        String permission = BetaServer.commandPermission(canonical.getName());
        if (permission == null) return true;
        try {
            Object player = GET_PLAYER.invoke(source);
            if (player == null) return true;
            return CommandPolicy.allow(true, Permissions.getPermissionValue(player, permission));
        } catch (ReflectiveOperationException ex) {
            return false;
        }
    }

    public static void register(CommandDispatcher<RetroCommandSource> dispatcher) {
        if (dispatcher.getRoot().getChild("stsync") != null) return;
        dispatcher.register(literal("stsync")
                .then(literal("1").executes(ctx -> sync(ctx.getSource(), false)))
                .then(literal("2").executes(ctx -> sync(ctx.getSource(), true))));
    }

    private static int sync(RetroCommandSource source, boolean subscribe) {
        try {
            Object player = GET_PLAYER.invoke(source);
            if (BetaServer.user(player) == null) return 0;
            return BetaServer.sync(player, subscribe, () -> snapshot(player), source::sendFeedback);
        } catch (ReflectiveOperationException ex) {
            return 0;
        }
    }

    private static List<String> snapshot(Object player) {
        RetroCommandSource source;
        try {
            source = (RetroCommandSource) FOR_PLAYER.invoke(null, player);
        } catch (ReflectiveOperationException ex) {
            return List.of();
        }
        var root = RetroCommandManager.getInstance().getDispatcher().getRoot();
        List<String> labels = new ArrayList<>();
        for (var child : root.getChildren()) {
            if (!child.getName().matches("[a-z0-9_-]{1,32}") || !child.canUse(source)) continue;
            var target = child.getRedirect();
            if (target != null && (root.getChild(target.getName()) != target || !target.canUse(source))) continue;
            labels.add(child.getName());
            if (labels.size() == 256) break;
        }
        return labels;
    }
}
