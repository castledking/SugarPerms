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

package me.lucko.luckperms.bukkit.context;

import me.lucko.luckperms.bukkit.LPBukkitPlugin;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.context.ImmutableContextSetImpl;
import net.luckperms.api.context.Context;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.context.ImmutableContextSet;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerEvent;
import org.jspecify.annotations.NonNull;

import java.util.Locale;
import java.util.Set;

/** World and dimension. Beta has no game modes. */
public class BetaPlayerCalculator implements ContextCalculator<Player> {
    private final LPBukkitPlugin plugin;
    private final boolean world;
    private final boolean dimensionType;

    public BetaPlayerCalculator(LPBukkitPlugin plugin, Set<String> disabled) {
        this.plugin = plugin;
        this.world = !disabled.contains(DefaultContextKeys.WORLD_KEY);
        this.dimensionType = !disabled.contains(DefaultContextKeys.DIMENSION_TYPE_KEY);

        if (this.world || this.dimensionType) {
            // The first three fire before the player moves, so look again one tick later.
            for (String type : new String[]{"PLAYER_TELEPORT", "PLAYER_PORTAL", "PLAYER_RESPAWN", "PLAYER_CHANGED_WORLD"}) {
                plugin.getEvents().onIfPresent(type, Event.Priority.Monitor, PlayerEvent.class, e ->
                        plugin.getBootstrap().getScheduler().executeSync(() -> plugin.getContextManager().signalContextUpdate(e.getPlayer())));
            }
        }
    }

    @Override
    public void calculate(@NonNull Player subject, @NonNull ContextConsumer consumer) {
        World current = subject.getWorld();
        if (current == null) {
            return;
        }
        if (this.dimensionType) {
            consumer.accept(DefaultContextKeys.DIMENSION_TYPE_KEY, dimension(current.getEnvironment()));
        }
        if (this.world) {
            this.plugin.getConfiguration().get(ConfigKeys.WORLD_REWRITES).rewriteAndSubmit(current.getName(), consumer);
        }
    }

    @Override
    public @NonNull ContextSet estimatePotentialContexts() {
        ImmutableContextSet.Builder builder = new ImmutableContextSetImpl.BuilderImpl();
        if (this.dimensionType) {
            for (World.Environment environment : World.Environment.values()) {
                builder.add(DefaultContextKeys.DIMENSION_TYPE_KEY, dimension(environment));
            }
        }
        if (this.world) {
            for (World loaded : this.plugin.getBootstrap().getServer().getWorlds()) {
                if (Context.isValidValue(loaded.getName())) {
                    builder.add(DefaultContextKeys.WORLD_KEY, loaded.getName());
                }
            }
        }
        return builder.build();
    }

    private static String dimension(World.Environment environment) {
        switch (environment) {
            case NORMAL: return "overworld";
            case NETHER: return "the_nether";
            default: return environment.name().toLowerCase(Locale.ROOT);
        }
    }
}
