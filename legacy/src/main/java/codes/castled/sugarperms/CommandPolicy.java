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

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.TreeSet;
import java.util.Properties;

/** The commands an owner opted into synthetic permissions, and the nodes they use. */
public final class CommandPolicy {
    private static final String SWITCH = "synthetic-command-permissions";
    private static final String PREFIX = "command.";
    private final Properties settings = new Properties();

    /**
     * @param example written to the file if it doesn't exist yet
     * @param wildcard if "command.*=auto" is allowed
     */
    public CommandPolicy(Path file, String example, boolean wildcard) throws IOException {
        if (Files.notExists(file)) {
            Files.write(file, example.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            settings.load(reader);
        }
        for (String key : settings.stringPropertyNames()) {
            String value = settings.getProperty(key).trim();
            settings.setProperty(key, value);
            if (key.equals(SWITCH) && (value.equals("true") || value.equals("false"))) continue;
            if (wildcard && key.equals(PREFIX + "*") && value.equals("auto")) continue;
            if (!key.matches("command[.][a-z0-9_-]+") || !value.matches("[a-z0-9_][a-z0-9_.-]*"))
                throw new IOException("Invalid command policy entry " + key);
        }
    }

    public boolean enabled() {
        return Boolean.parseBoolean(settings.getProperty(SWITCH));
    }

    /** The node for a command, or null if the command isn't managed. */
    public String permission(String root, String automatic) {
        if (!enabled()) return null;
        String node = settings.getProperty(PREFIX + root, settings.getProperty(PREFIX + "*"));
        return "auto".equals(node) ? automatic : node;
    }

    /** The commands named one by one. */
    public Set<String> declared() {
        Set<String> names = new TreeSet<>();
        for (String key : settings.stringPropertyNames()) {
            if (key.startsWith(PREFIX) && !key.equals(PREFIX + "*")) names.add(key.substring(PREFIX.length()));
        }
        return names;
    }
}
