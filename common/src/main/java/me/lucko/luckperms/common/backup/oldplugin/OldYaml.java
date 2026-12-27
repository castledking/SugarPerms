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

package me.lucko.luckperms.common.backup.oldplugin;

import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.reader.UnicodeReader;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads YAML as text, lists and maps.
 *
 * <p>Nothing is turned into a number or date, because the player 0123 would become 83. Only uses what every
 * version of SnakeYAML has, as Bukkit servers bring their own.</p>
 */
final class OldYaml {
    private OldYaml() {}

    /** The map a file consists of, empty if the file is. */
    static Map<String, Object> read(Path file) throws OldFilesException {
        Object root;
        try (Reader reader = new UnicodeReader(Files.newInputStream(file))) {
            Node node = new Yaml().compose(reader);
            root = node == null ? null : convert(node);
        } catch (IOException | YAMLException e) {
            throw new OldFilesException("Unable to read " + file + ": " + e.getMessage());
        }
        if (root != null && !(root instanceof Map)) {
            throw new OldFilesException("Unable to read " + file + ": it has no groups or users");
        }
        return map(root);
    }

    private static Object convert(Node node) {
        if (node instanceof ScalarNode) {
            String text = ((ScalarNode) node).getValue();
            if (node.getTag().equals(Tag.NULL)) {
                return null;
            }
            // yes and on are true as well
            return node.getTag().equals(Tag.BOOL) ? String.valueOf(text.matches("(?i)yes|true|on")) : text;
        }
        if (node instanceof SequenceNode) {
            List<Object> list = new ArrayList<>();
            for (Node entry : ((SequenceNode) node).getValue()) {
                list.add(convert(entry));
            }
            return list;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        Map<String, Object> merged = new LinkedHashMap<>();
        for (NodeTuple entry : ((MappingNode) node).getValue()) {
            if (entry.getKeyNode().getTag().equals(Tag.MERGE)) {
                merged.putAll(map(convert(entry.getValueNode())));
            } else if (entry.getKeyNode() instanceof ScalarNode) {
                map.put(((ScalarNode) entry.getKeyNode()).getValue(), convert(entry.getValueNode()));
            }
        }
        merged.forEach(map::putIfAbsent);
        return map;
    }

    /** Empty if it is something else. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : Collections.emptyMap();
    }

    /** Empty if it is something else. */
    static List<String> list(Object value) {
        List<String> texts = new ArrayList<>();
        if (value instanceof List) {
            for (Object entry : (List<?>) value) {
                if (entry != null) {
                    texts.add(entry.toString());
                }
            }
        }
        return texts;
    }

    static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
