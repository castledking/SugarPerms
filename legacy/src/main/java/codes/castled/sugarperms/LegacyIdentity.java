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

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

public final class LegacyIdentity {
    private LegacyIdentity() {}

    /** How a server that may know real account ids picks the id permissions are stored under. */
    public enum Mode {
        /** The account id if this server verified the login, otherwise an id made from the name. */
        AUTO,
        /** Whatever id the server reports. Only for servers behind something that verifies logins. */
        SERVER,
        /** Always an id made from the name. */
        NAME;

        public static Mode parse(String value) {
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("legacy-identity must be auto, server or name, not '" + value + "'");
            }
        }
    }

    /**
     * Picks the id of a player.
     *
     * <p>Some Beta servers look up the account id that belongs to a name without checking that the
     * player owns the account. Such an id proves nothing, so AUTO only takes one from a verified login.</p>
     *
     * @param reported the id the server reports, or null if it has none
     * @param verified if the server checked this login with the session service
     */
    public static UUID choose(Mode mode, String name, UUID reported, boolean verified) {
        if (reported != null) {
            if (mode == Mode.SERVER) return authenticated(reported);
            if (mode == Mode.AUTO && verified && reported.version() == 4) return authenticated(reported);
        }
        return beta(name);
    }

    public static UUID authenticated(UUID id) {
        return Objects.requireNonNull(id);
    }

    public static UUID offline(String name) {
        return named("OfflinePlayer:", name);
    }

    public static UUID beta(String name) {
        return named("SugarPerms:beta:", name);
    }

    private static UUID named(String prefix, String name) {
        if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("Empty player name");
        return UUID.nameUUIDFromBytes((prefix + name).getBytes(StandardCharsets.UTF_8));
    }
}
