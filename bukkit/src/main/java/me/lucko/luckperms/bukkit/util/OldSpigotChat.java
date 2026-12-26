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

package me.lucko.luckperms.bukkit.util;

import me.lucko.luckperms.common.locale.TranslationManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Sends messages to players on Spigot and Paper for Minecraft 1.7.10.
 *
 * <p>These servers let 1.8 clients in, so their chat packet has a constructor that takes the position of a
 * message. The adventure-platform library takes it for the one of 1.19, passes the wrong arguments, and drops
 * the message without a word.</p>
 */
public final class OldSpigotChat {
    private OldSpigotChat() {}

    /** If this server needs it. No other version has both this package name and this constructor. */
    public static final boolean NEEDED = isNeeded();

    // 16 colours, and hover texts as they were before Minecraft 1.16
    private static final GsonComponentSerializer SERIALIZER = GsonComponentSerializer.builder().downsampleColors().emitLegacyHoverEvent().build();

    private static boolean isNeeded() {
        try {
            String packets = CraftBukkitImplementation.obc("").replace("org.bukkit.craftbukkit", "net.minecraft.server");
            Class<?> component = Class.forName(packets + "IChatBaseComponent");
            Class.forName(packets + "PacketPlayOutChat").getConstructor(component, int.class);
            Player.Spigot.class.getMethod("sendMessage", BaseComponent[].class);
            return Bukkit.getServer().getClass().getName().contains(".v1_7_");
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    public static void send(Player player, Component message) {
        Component rendered = TranslationManager.render(message, PlayerLocaleUtil.getLocale(player));
        player.spigot().sendMessage(ComponentSerializer.parse(SERIALIZER.serialize(rendered)));
    }
}
