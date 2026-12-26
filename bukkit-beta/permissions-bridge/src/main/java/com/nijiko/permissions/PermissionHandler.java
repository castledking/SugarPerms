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

package com.nijiko.permissions;

import org.bukkit.entity.Player;
import org.bukkit.util.config.Configuration;

import java.io.File;
import java.util.Map;

/**
 * The methods of "Permissions" 2.x, for binary compatibility. It has to be an abstract class.
 *
 * <p>Those without a world are from 2.7.2 and older. The last four are from 3.x, because some plugins
 * call them without looking at the version.</p>
 */
@SuppressWarnings("unused")
public abstract class PermissionHandler {
    public abstract boolean has(Player player, String permission);
    public abstract boolean has(String world, String user, String permission);
    public abstract boolean permission(Player player, String permission);
    public abstract boolean permission(String world, String user, String permission);

    public abstract String getGroup(String world, String user);
    public abstract String getGroup(String user);
    public abstract String[] getGroups(String world, String user);
    public abstract String[] getGroups(String user);
    public abstract boolean inGroup(String world, String user, String group);
    public abstract boolean inGroup(String user, String group);
    public abstract boolean inSingleGroup(String world, String user, String group);

    public abstract String getGroupPrefix(String world, String group);
    public abstract String getGroupPrefix(String group);
    public abstract String getGroupSuffix(String world, String group);
    public abstract String getGroupSuffix(String group);
    public abstract boolean canGroupBuild(String world, String group);
    public abstract boolean canGroupBuild(String group);

    public abstract String getGroupPermissionString(String world, String group, String key);
    public abstract String getGroupPermissionString(String group, String key);
    public abstract int getGroupPermissionInteger(String world, String group, String key);
    public abstract int getGroupPermissionInteger(String group, String key);
    public abstract boolean getGroupPermissionBoolean(String world, String group, String key);
    public abstract boolean getGroupPermissionBoolean(String group, String key);
    public abstract double getGroupPermissionDouble(String world, String group, String key);
    public abstract double getGroupPermissionDouble(String group, String key);

    public abstract String getUserPermissionString(String world, String user, String key);
    public abstract String getUserPermissionString(String user, String key);
    public abstract int getUserPermissionInteger(String world, String user, String key);
    public abstract int getUserPermissionInteger(String user, String key);
    public abstract boolean getUserPermissionBoolean(String world, String user, String key);
    public abstract boolean getUserPermissionBoolean(String user, String key);
    public abstract double getUserPermissionDouble(String world, String user, String key);
    public abstract double getUserPermissionDouble(String user, String key);

    public abstract String getPermissionString(String world, String user, String key);
    public abstract String getPermissionString(String user, String key);
    public abstract int getPermissionInteger(String world, String user, String key);
    public abstract int getPermissionInteger(String user, String key);
    public abstract boolean getPermissionBoolean(String world, String user, String key);
    public abstract boolean getPermissionBoolean(String user, String key);
    public abstract double getPermissionDouble(String world, String user, String key);
    public abstract double getPermissionDouble(String user, String key);

    public abstract void addGroupInfo(String world, String group, String key, Object value);
    public abstract void removeGroupInfo(String world, String group, String key);
    public abstract void addUserPermission(String world, String user, String permission);
    public abstract void removeUserPermission(String world, String user, String permission);

    public abstract void setDefaultWorld(String world);
    public abstract void setDirectory(File directory);
    public abstract boolean loadWorld(String world);
    public abstract void forceLoadWorld(String world);
    public abstract boolean checkWorld(String world);
    public abstract void load();
    public abstract void load(String world, Configuration configuration);
    public abstract void reload();
    public abstract boolean reload(String world);
    public abstract void save(String world);
    public abstract void saveAll();

    public abstract void setCache(Map<String, Boolean> cache);
    public abstract void setCache(String world, Map<String, Boolean> cache);
    public abstract void setCacheItem(String user, String permission, boolean value);
    public abstract void setCacheItem(String world, String user, String permission, boolean value);
    public abstract Map<String, Boolean> getCache();
    public abstract Map<String, Boolean> getCache(String world);
    public abstract boolean getCacheItem(String user, String permission);
    public abstract boolean getCacheItem(String world, String user, String permission);
    public abstract void removeCachedItem(String user, String permission);
    public abstract void removeCachedItem(String world, String user, String permission);
    public abstract void clearCache();
    public abstract void clearCache(String world);
    public abstract void clearAllCache();

    public abstract String getPrimaryGroup(String world, String user);
    public abstract String getUserPrefix(String world, String user);
    public abstract String getUserSuffix(String world, String user);
    public abstract boolean canUserBuild(String world, String user);
}
