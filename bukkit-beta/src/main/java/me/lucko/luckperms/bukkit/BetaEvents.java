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

import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.util.function.Consumer;

/**
 * Registers events the way CraftBukkit 1060 does it. Poseidon and UberBukkit still support that,
 * and event annotations don't exist everywhere.
 */
public final class BetaEvents implements Listener {
    private final PluginManager manager;
    private final Plugin owner;

    BetaEvents(LPBukkitBootstrap bootstrap) {
        this.manager = bootstrap.getServer().getPluginManager();
        this.owner = bootstrap.getLoader();
    }

    public <E extends Event> void on(Event.Type type, Event.Priority priority, Class<E> eventClass, Consumer<E> handler) {
        this.manager.registerEvent(type, this, (listener, event) -> {
            if (eventClass.isInstance(event)) {
                handler.accept(eventClass.cast(event));
            }
        }, priority, this.owner);
    }

    /** For events only some servers have. */
    public <E extends Event> void onIfPresent(String type, Event.Priority priority, Class<E> eventClass, Consumer<E> handler) {
        Event.Type found;
        try {
            found = Event.Type.valueOf(type);
        } catch (IllegalArgumentException e) {
            return;
        }
        on(found, priority, eventClass, handler);
    }
}
