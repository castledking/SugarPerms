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
import me.lucko.luckperms.common.context.ImmutableContextSetImpl;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.context.ImmutableContextSet;
import org.jspecify.annotations.NonNull;

import java.util.Set;

/** These versions have numbers for their worlds. The usual three get the names they have today. */
public class ModsPlayerCalculator implements ContextCalculator<ModsPlayer> {
    private final ModsPlugin plugin;
    private final boolean gameMode;
    private final boolean world;
    private final boolean dimensionType;

    public ModsPlayerCalculator(ModsPlugin plugin, Set<String> disabled) {
        this.plugin = plugin;
        this.gameMode = !disabled.contains(DefaultContextKeys.GAMEMODE_KEY);
        this.world = !disabled.contains(DefaultContextKeys.WORLD_KEY);
        this.dimensionType = !disabled.contains(DefaultContextKeys.DIMENSION_TYPE_KEY);
    }

    @Override
    public void calculate(@NonNull ModsPlayer player, @NonNull ContextConsumer consumer) {
        Game game = this.plugin.getBootstrap().getGame();
        String mode = this.gameMode ? game.gameMode(player.getEntity()) : null;
        if (mode != null) {
            consumer.accept(DefaultContextKeys.GAMEMODE_KEY, mode);
        }
        String world = name(game.dimension(player.getEntity()));
        if (this.dimensionType) {
            consumer.accept(DefaultContextKeys.DIMENSION_TYPE_KEY, world);
        }
        if (this.world) {
            this.plugin.getConfiguration().get(ConfigKeys.WORLD_REWRITES).rewriteAndSubmit(world, consumer);
        }
    }

    @Override
    public @NonNull ContextSet estimatePotentialContexts() {
        ImmutableContextSet.Builder builder = new ImmutableContextSetImpl.BuilderImpl();
        if (this.gameMode) {
            for (String mode : new String[]{"survival", "creative", "adventure"}) {
                builder.add(DefaultContextKeys.GAMEMODE_KEY, mode);
            }
        }
        for (int dimension = -1; dimension <= 1; dimension++) {
            if (this.dimensionType) {
                builder.add(DefaultContextKeys.DIMENSION_TYPE_KEY, name(dimension));
            }
            if (this.world) {
                builder.add(DefaultContextKeys.WORLD_KEY, name(dimension));
            }
        }
        return builder.build();
    }

    private static String name(int dimension) {
        switch (dimension) {
            case 0: return "overworld";
            case -1: return "the_nether";
            case 1: return "the_end";
            default: return "dim" + dimension; // like the folder of its world
        }
    }
}
