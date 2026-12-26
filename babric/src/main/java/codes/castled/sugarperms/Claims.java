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

import me.lucko.fabric.api.permissions.v0.Permissions;
import java.util.Locale;

public final class Claims {
    // Resolve the canonical operation after GP3D has parsed aliases. Its ownership
    // and staff checks still run even when the permission provider returns true.
    public static boolean allowed(Object player, String[] args) {
        try {
            var commands = Class.forName("com.griefprevention.legacy.LegacyCommands");
            String node = (String) commands.getMethod("staffPermission", String[].class).invoke(null, (Object) args);
            if (node == null) node = ordinary(args);
            if (Permissions.check(player, "griefprevention." + node, true)) return true;
            player.getClass().getMethod("method_490", String.class).invoke(player, "You lack permission for this command.");
        } catch (ReflectiveOperationException ex) {
            System.err.println("[SugarPerms] Unsupported GP3D operation: " + ex);
        }
        return false;
    }

    static String ordinary(String[] args) {
        if (args.length == 0) return "claims";
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "claim", "3d" -> "createclaims";
            case "basicmode" -> "basicclaims";
            case "shape" -> "shapedclaims";
            case "sub" -> args.length == 3 ? "3dsubdivideclaims" : "subdivideclaims";
            case "subshape" -> "shapedsubdivideclaims";
            case "trust" -> args.length != 3 ? "trust" : switch (args[2].toLowerCase(Locale.ROOT)) {
                case "access" -> "accesstrust";
                case "container" -> "containertrust";
                case "manage" -> "managetrust";
                default -> "trust";
            };
            case "untrust" -> "untrust";
            case "trustlist" -> "trustlist";
            case "list" -> "claimslist";
            case "kit" -> "claimkit";
            case "delete" -> "abandonclaim";
            case "restrict" -> "restrictsubclaim";
            case "pvp" -> "claimpvp";
            case "resize", "expand", "extend" -> "extendclaim";
            case "merge" -> "mergeclaims";
            default -> "claims";
        };
    }
}
