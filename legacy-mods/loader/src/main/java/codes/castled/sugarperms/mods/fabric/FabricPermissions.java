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

package codes.castled.sugarperms.mods.fabric;

import codes.castled.sugarperms.mods.Hooks;
import me.lucko.fabric.api.permissions.v0.OptionRequestEvent;
import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;
import net.fabricmc.fabric.api.util.TriState;
import org.apache.logging.log4j.LogManager;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Optional;

/** Answers the Fabric Permissions API, which is part of this mod, and the one of Legacy Fabric API. */
final class FabricPermissions {
    private static final String LEGACY_FABRIC = "net.legacyfabric.fabric.api.permission.v1.";
    private static final PermissionCheckEvent CHECK = (source, permission) -> {
        Boolean answer = Hooks.check(source, permission);
        return answer == null ? TriState.DEFAULT : TriState.of(answer);
    };
    private static final OptionRequestEvent OPTION = (source, key) -> Optional.ofNullable(Hooks.option(source, key));

    private FabricPermissions() {}

    static void install(ClassLoader loader) {
        PermissionCheckEvent.EVENT.register(CHECK);
        OptionRequestEvent.EVENT.register(OPTION);

        Class<?> holder;
        Class<?> api;
        try {
            holder = Class.forName(LEGACY_FABRIC + "PermissionsApiHolder", true, loader);
            api = Class.forName(LEGACY_FABRIC + "PlayerPermissionsApi", false, loader);
        } catch (ClassNotFoundException e) {
            return; // Legacy Fabric API isn't here
        } catch (LinkageError e) {
            // Old versions need a class that only clients have.
            LogManager.getLogger("LuckPerms").warn("This version of Legacy Fabric API has a permission API that doesn't work on servers: " + e);
            return;
        }
        try {
            // The answer of the API itself, which is yes for operators. Mods are done loading, so it is there by now.
            Object other = holder.getMethod("getPlayerPermissionsApi").invoke(null);
            Object ours = Proxy.newProxyInstance(loader, new Class<?>[]{api}, (self, method, args) -> {
                if (method.getName().equals("getId")) {
                    return "sugarperms";
                } else if (!method.getName().equals("hasPermission")) {
                    return method.invoke(api, args); // toString and so on
                }
                Boolean answer = Hooks.check(args[0], (String) args[1]);
                if (answer != null) {
                    return answer;
                }
                try {
                    return other != null && (Boolean) method.invoke(other, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
            if (!(Boolean) holder.getMethod("setPlayerPermissionsApi", api).invoke(null, ours)) {
                LogManager.getLogger("LuckPerms").warn("Another mod answers the permission API of Legacy Fabric. SugarPerms has no say in it.");
            }
        } catch (ReflectiveOperationException e) {
            LogManager.getLogger("LuckPerms").error("Unable to provide permissions to mods that use the permission API of Legacy Fabric", e);
        }
    }
}
