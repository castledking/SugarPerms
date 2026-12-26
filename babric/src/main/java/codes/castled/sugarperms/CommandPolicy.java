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

import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.util.TriState;

public final class CommandPolicy {
    private final Properties settings = new Properties();

    CommandPolicy(Path file) throws IOException {
        if (Files.notExists(file)) {
            Files.writeString(file, """
                    synthetic-command-permissions=false
                    # Only declared roots are managed. Use auto for retrocommands.command.<root>.
                    # command.whoami=auto
                    # command.msg=chat.private
                    """, StandardOpenOption.CREATE_NEW);
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            settings.load(reader);
        }
        for (String key : settings.stringPropertyNames()) {
            if (key.equals("synthetic-command-permissions") && Set.of("true","false").contains(settings.getProperty(key))) continue;
            if (!key.matches("command[.][a-z0-9_-]+") || !settings.getProperty(key).matches("[a-z0-9_][a-z0-9_.-]*"))
                throw new IOException("Invalid command policy entry " + key);
        }
    }

    String permission(String root) {
        if (!Boolean.parseBoolean(settings.getProperty("synthetic-command-permissions"))) return null;
        String node = settings.getProperty("command." + root);
        return "auto".equals(node) ? "retrocommands.command." + root : node;
    }

    static boolean allow(boolean nativeAllowed, TriState answer) {
        return nativeAllowed && answer.orElse(true);
    }
}
