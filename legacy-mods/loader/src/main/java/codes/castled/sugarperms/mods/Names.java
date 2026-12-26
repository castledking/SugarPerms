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

package codes.castled.sugarperms.mods;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * What this loader calls the parts of the game that are used here.
 *
 * <p>Every loader renames the game's classes in its own way, but keeps those names from version to
 * version. So one small table is enough for all of them.</p>
 */
public final class Names {
    public static final String SERVER = "net/minecraft/server/MinecraftServer";
    private static final String[] INTERMEDIARIES = {"ornithe-gen2", "ornithe-gen1", "legacy-fabric", "legacy-fabric-v2"};
    private static final String[] MARKERS = {"player", "players", "login"};

    private final Properties table;
    private final String namespace;
    private boolean early;

    private Names(Properties table, String namespace) {
        this.table = table;
        this.namespace = namespace;
    }

    public static Names forge() {
        return new Names(load(), "forge");
    }

    /** Finds out which names the game has, without loading its classes. */
    public static Names detect(ClassLoader loader) {
        Properties table = load();
        for (String namespace : INTERMEDIARIES) {
            Names names = new Names(table, namespace);
            if (names.exist(loader)) {
                return names;
            }
        }
        throw new IllegalStateException("This file of SugarPerms supports Minecraft Beta 1.7.3 to 1.12.2 on Ornithe, and 1.3.2 to 1.12.2 on Legacy Fabric. "
                + "This is another version, or another loader. Babric has its own file.");
    }

    private boolean exist(ClassLoader loader) {
        for (String key : MARKERS) {
            if (!exists(loader, key)) {
                return false;
            }
        }
        this.early = !exists(loader, "commands") && exists(loader, "handler");
        return this.early || exists(loader, "commands") && exists(loader, "command");
    }

    private boolean exists(ClassLoader loader, String key) {
        for (String name : any(key)) {
            if (loader.getResource(name + ".class") != null) {
                return true;
            }
        }
        return false;
    }

    /** Up to Minecraft 1.2.5, see {@link EarlyGame}. */
    public boolean isEarly() {
        return this.early;
    }

    private static Properties load() {
        Properties table = new Properties();
        try (InputStream in = Names.class.getClassLoader().getResourceAsStream("sugarperms-names.properties")) {
            table.load(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return table;
    }

    /** Every name this had in the supported versions. */
    public String[] all(String key) {
        String[] names = any(key);
        if (names.length == 0) {
            throw new IllegalArgumentException(this.namespace + " has no name for " + key);
        }
        return names;
    }

    /** As above, for something that not every loader has. */
    public String[] any(String key) {
        String value = this.table.getProperty(this.namespace + "." + key);
        return value == null ? new String[0] : value.split("\\|");
    }

    public boolean is(String key, String name) {
        for (String candidate : any(key)) {
            if (candidate.equals(name)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return this.namespace;
    }
}
