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

package me.lucko.luckperms.bukkit.inject.permissible;

import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/** The Beta version of the injector of the same name in the modern Bukkit module. */
public final class PermissibleInjector {
    private PermissibleInjector() {}

    private static final Field PLAYER_PERMISSIBLE_FIELD;
    private static final Field ATTACHMENTS_FIELD;
    private static final Field PERMISSIONS_FIELD;

    static {
        try {
            PLAYER_PERMISSIBLE_FIELD = Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity").getDeclaredField("perm");
            PLAYER_PERMISSIBLE_FIELD.setAccessible(true);
            ATTACHMENTS_FIELD = PermissibleBase.class.getDeclaredField("attachments");
            ATTACHMENTS_FIELD.setAccessible(true);
            PERMISSIONS_FIELD = PermissibleBase.class.getDeclaredField("permissions");
            PERMISSIONS_FIELD.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static void inject(Player player, LuckPermsPermissible newPermissible) throws ReflectiveOperationException {
        PermissibleBase oldPermissible = (PermissibleBase) PLAYER_PERMISSIBLE_FIELD.get(player);
        if (oldPermissible instanceof LuckPermsPermissible) {
            throw new IllegalStateException("LPPermissible already injected into player " + player);
        }

        // Move attachments over from the old permissible
        List<PermissionAttachment> attachments = (List<PermissionAttachment>) ATTACHMENTS_FIELD.get(oldPermissible);
        newPermissible.convertAndAddAttachments(attachments);
        attachments.clear();

        // What the private clearPermissions method does
        Map<String, PermissionAttachmentInfo> permissions = (Map<String, PermissionAttachmentInfo>) PERMISSIONS_FIELD.get(oldPermissible);
        for (String name : permissions.keySet()) {
            player.getServer().getPluginManager().unsubscribeFromPermission(name, player);
        }
        player.getServer().getPluginManager().unsubscribeFromDefaultPerms(false, player);
        player.getServer().getPluginManager().unsubscribeFromDefaultPerms(true, player);
        permissions.clear();

        newPermissible.getActive().set(true);
        newPermissible.setOldPermissible(oldPermissible);
        PLAYER_PERMISSIBLE_FIELD.set(player, newPermissible);
    }

    /**
     * @param dummy if the player is leaving, so that nothing can be granted to them any more
     */
    public static void uninject(Player player, boolean dummy) throws ReflectiveOperationException {
        PermissibleBase permissible = (PermissibleBase) PLAYER_PERMISSIBLE_FIELD.get(player);
        if (!(permissible instanceof LuckPermsPermissible)) {
            return;
        }

        LuckPermsPermissible lpPermissible = (LuckPermsPermissible) permissible;
        lpPermissible.clearPermissions();
        lpPermissible.getActive().set(false);

        if (dummy) {
            PLAYER_PERMISSIBLE_FIELD.set(player, DummyPermissibleBase.INSTANCE);
        } else {
            PermissibleBase replacement = lpPermissible.getOldPermissible();
            PLAYER_PERMISSIBLE_FIELD.set(player, replacement != null ? replacement : new PermissibleBase(player));
            player.recalculatePermissions();
        }
    }

    public static @Nullable LuckPermsPermissible get(Player player) {
        try {
            Object permissible = PLAYER_PERMISSIBLE_FIELD.get(player);
            return permissible instanceof LuckPermsPermissible ? (LuckPermsPermissible) permissible : null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }
}
