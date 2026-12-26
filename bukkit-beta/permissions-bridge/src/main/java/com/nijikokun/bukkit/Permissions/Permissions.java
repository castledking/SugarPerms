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

package com.nijikokun.bukkit.Permissions;

import com.nijiko.permissions.PermissionHandler;
import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Logger;

/**
 * Has the name and the public members of the "Permissions" 2.x plugin, so that plugins find it.
 * The answers come from SugarPerms, see {@link LuckPermsHandler}.
 */
public class Permissions extends JavaPlugin {
    public static Logger log = Logger.getLogger("Minecraft");
    public static String name = "Permissions";
    public static String version = "2.7.4";
    public static String codename = "SugarPerms";
    public static PluginDescriptionFile description;
    public static Plugin instance;
    public static Server Server;
    /** Some plugins use this instead of {@link #getHandler()}. */
    public static PermissionHandler Security;

    @Override
    public void onLoad() {
        setupPermissions();
    }

    @Override
    public void onEnable() {
        log.info("[Permissions] " + getDescription().getDescription());
    }

    @Override
    public void onDisable() {
    }

    /** Never null, also if a plugin asks before this one is enabled. */
    public PermissionHandler getHandler() {
        setupPermissions();
        return Security;
    }

    public void setupPermissions() {
        if (Security == null) {
            description = getDescription();
            instance = this;
            Server = getServer();
            Security = new LuckPermsHandler(getServer(), log);
        }
    }
}
