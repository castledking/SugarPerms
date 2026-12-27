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

import codes.castled.sugarperms.LegacyIdentity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/** Decides which id a player's data is stored under. See {@code legacy-identity} in config.yml. */
public final class BetaIdentity {
    // CraftBukkit 1060 has no player ids. Poseidon and UberBukkit do, each in their own way.
    private static final Method PLAYER_ID = method("org.bukkit.entity.Player", "getUniqueId");
    private static final Method CACHED_NAME = method("com.projectposeidon.api.PoseidonUUID", "getPlayerUsernameFromUUID", UUID.class);
    private static final Method CACHED_ID = method("com.projectposeidon.api.PoseidonUUID", "getPlayerUUIDFromCache", String.class, boolean.class);
    // UberBukkit lets the names on this list in without a check, even in online mode.
    private static final Method ALLOWLIST = method("com.legacyminecraft.poseidon.util.CrackedAllowlist", "get");

    private final LPBukkitBootstrap bootstrap;
    private final LegacyIdentity.Mode mode;

    BetaIdentity(LPBukkitBootstrap bootstrap, LegacyIdentity.Mode mode) {
        this.bootstrap = bootstrap;
        this.mode = mode;
    }

    public LegacyIdentity.Mode mode() {
        return this.mode;
    }

    public UUID of(Player player) {
        return choose(player.getName(), (UUID) call(PLAYER_ID, player));
    }

    /** Before the player exists. The server has looked the id up by now, if it does that. */
    public UUID beforeLogin(String name) {
        UUID id = (UUID) call(CACHED_ID, null, name, true);
        return choose(name, id != null ? id : (UUID) call(CACHED_ID, null, name, false));
    }

    /** What the server calls the owner of one of its own ids. Null if it doesn't know. */
    String nameOf(UUID reported) {
        return (String) call(CACHED_NAME, null, reported);
    }

    /** For someone who may never have been here. Null if this server verifies accounts and doesn't know theirs. */
    UUID lookup(String name) {
        UUID id = (UUID) call(CACHED_ID, null, name, true);
        id = id != null ? id : (UUID) call(CACHED_ID, null, name, false);
        boolean needsId = this.mode == LegacyIdentity.Mode.SERVER || (this.mode == LegacyIdentity.Mode.AUTO && isVerified(name));
        return id == null && PLAYER_ID != null && needsId ? null : choose(name, id);
    }

    public UUID choose(String name, UUID reported) {
        return LegacyIdentity.choose(this.mode, name, reported, isVerified(name));
    }

    private boolean isVerified(String name) {
        if (!this.bootstrap.getServer().getOnlineMode()) {
            return false;
        }
        if (ALLOWLIST == null) {
            return true;
        }
        Object list = call(ALLOWLIST, null);
        try {
            return Boolean.FALSE.equals(list.getClass().getMethod("contains", String.class).invoke(list, name));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false; // can't tell, so don't trust it
        }
    }

    private static Method method(String owner, String name, Class<?>... parameters) {
        try {
            return Class.forName(owner).getMethod(name, parameters);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static Object call(Method method, Object target, Object... arguments) {
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target, arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to read the player id from the server", e);
        }
    }
}
