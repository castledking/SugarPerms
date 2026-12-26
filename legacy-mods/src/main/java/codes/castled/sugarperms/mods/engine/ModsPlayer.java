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
import me.lucko.luckperms.common.context.manager.QueryOptionsSupplier;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.verbose.event.CheckOrigin;
import net.luckperms.api.util.Tristate;

import java.util.Objects;
import java.util.UUID;

/** Someone who is online. The game replaces its own player object when they respawn, this one stays. */
public final class ModsPlayer {
    private final Game game;
    private final UUID uniqueId;
    private final String name;
    private volatile Object entity;
    private volatile User user;
    private volatile QueryOptionsSupplier queryOptions;

    private int dimension;
    private String gameMode;
    private Boolean op;

    ModsPlayer(Game game, UUID uniqueId, String name, Object entity) {
        this.game = game;
        this.uniqueId = uniqueId;
        this.name = name;
        this.entity = entity;
        hasMoved();
    }

    void setUser(User user, ModsContextManager contextManager) {
        this.queryOptions = contextManager.createQueryOptionsSupplier(this);
        this.user = user;
    }

    void setEntity(Object entity) {
        this.entity = entity;
    }

    public UUID getUniqueId() {
        return this.uniqueId;
    }

    public String getName() {
        return this.name;
    }

    public Object getEntity() {
        return this.entity;
    }

    QueryOptionsSupplier getQueryOptions() {
        return this.queryOptions;
    }

    /** Until the data is there, the answer is no. */
    Tristate check(String permission) {
        User user = this.user;
        if (user == null) {
            return Tristate.FALSE;
        }
        return user.getCachedData().getPermissionData(this.queryOptions.getQueryOptions())
                .checkPermission(permission, CheckOrigin.PLATFORM_API_HAS_PERMISSION).result();
    }

    String option(String key) {
        User user = this.user;
        return user == null ? null : user.getCachedData().getMetaData(this.queryOptions.getQueryOptions())
                .getMetaOrChatMetaValue(key, CheckOrigin.PLATFORM_API);
    }

    /** If the world or game mode is another one than last time. */
    boolean hasMoved() {
        int dimension = this.game.dimension(this.entity);
        String gameMode = this.game.gameMode(this.entity);
        boolean moved = dimension != this.dimension || !Objects.equals(gameMode, this.gameMode);
        this.dimension = dimension;
        this.gameMode = gameMode;
        return moved;
    }

    void setOp(boolean op) {
        // the game writes its list to disk each time
        if (this.op == null || this.op != op) {
            this.op = op;
            this.game.setOp(this.entity, op);
        }
    }
}
