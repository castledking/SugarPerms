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

package me.lucko.fabric.api.permissions.v0;

import net.fabricmc.fabric.api.util.TriState;
import java.util.function.Predicate;

public interface Permissions {
    static TriState getPermissionValue(Object player, String permission) {
        for (PermissionCheckEvent provider : PermissionCheckEvent.EVENT.providers) {
            TriState answer = provider.onPermissionCheck(player, permission);
            if (answer != TriState.DEFAULT) return answer;
        }
        return TriState.DEFAULT;
    }

    static boolean check(Object player, String permission, boolean fallback) {
        return getPermissionValue(player, permission).orElse(fallback);
    }

    static boolean check(Object player, String permission) {
        return check(player, permission, false);
    }

    static <T> Predicate<T> require(String permission, boolean fallback) {
        return player -> check(player, permission, fallback);
    }

    static <T> Predicate<T> require(String permission) {
        return require(permission, false);
    }
}
