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

import java.lang.reflect.Method;
import java.util.Locale;

/** What GriefPrevention3D for old Fabric versions calls the permission of a command, which it doesn't check there itself. */
public final class ClaimPermissions {
    private ClaimPermissions() {}

    /**
     * @param loader where GriefPrevention3D is
     * @param args the command, after GriefPrevention3D has replaced other names of it
     */
    public static String of(ClassLoader loader, String[] args) throws ReflectiveOperationException {
        Method staff = Class.forName("com.griefprevention.legacy.LegacyCommands", true, loader).getMethod("staffPermission", String[].class);
        String name = (String) staff.invoke(null, (Object) args);
        return "griefprevention." + (name == null ? ordinary(args) : name);
    }

    static String ordinary(String[] args) {
        if (args.length == 0) {
            return "claims";
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "claim":
            case "3d":
                return "createclaims";
            case "basicmode":
                return "basicclaims";
            case "shape":
                return "shapedclaims";
            case "sub":
                return args.length == 3 ? "3dsubdivideclaims" : "subdivideclaims";
            case "subshape":
                return "shapedsubdivideclaims";
            case "trust":
                return trust(args.length == 3 ? args[2].toLowerCase(Locale.ROOT) : "");
            case "untrust":
                return "untrust";
            case "trustlist":
                return "trustlist";
            case "list":
                return "claimslist";
            case "kit":
                return "claimkit";
            case "delete":
                return "abandonclaim";
            case "restrict":
                return "restrictsubclaim";
            case "pvp":
                return "claimpvp";
            case "resize":
            case "expand":
            case "extend":
                return "extendclaim";
            case "merge":
                return "mergeclaims";
            default:
                return "claims";
        }
    }

    private static String trust(String kind) {
        switch (kind) {
            case "access":
                return "accesstrust";
            case "container":
                return "containertrust";
            case "manage":
                return "managetrust";
            default:
                return "trust";
        }
    }
}
