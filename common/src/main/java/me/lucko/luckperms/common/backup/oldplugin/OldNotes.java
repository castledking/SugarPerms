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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What somebody who imports old files should know, each with the things it is about. */
public final class OldNotes {
    private static final int SHOWN = 10;

    private final Map<String, Set<String>> notes = new LinkedHashMap<>();

    void add(String note, String about) {
        this.notes.computeIfAbsent(note, k -> new LinkedHashSet<>()).add(about);
    }

    /** One line for each note, with no more than a few examples if {@code brief}. */
    public List<String> lines(boolean brief) {
        List<String> lines = new ArrayList<>();
        this.notes.forEach((note, about) -> {
            List<String> shown = new ArrayList<>(about);
            String more = "";
            if (brief && shown.size() > SHOWN) {
                more = " and " + (shown.size() - SHOWN) + " more";
                shown = shown.subList(0, SHOWN);
            }
            lines.add(note + ": " + String.join(", ", shown) + more);
        });
        return lines;
    }

    /** If {@link #lines} leaves something out when it is brief. */
    public boolean isLong() {
        return this.notes.values().stream().anyMatch(x -> x.size() > SHOWN);
    }
}
