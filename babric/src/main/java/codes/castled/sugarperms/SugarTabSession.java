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

import java.util.*;
import java.util.function.*;

final class SugarTabSession {
    final long start;
    final boolean subscribe;
    private final Supplier<List<String>> snapshot;
    private final Consumer<String> output;
    private List<String> last;

    SugarTabSession(long start, boolean subscribe, Supplier<List<String>> snapshot, Consumer<String> output) {
        this.start = start;
        this.subscribe = subscribe;
        this.snapshot = snapshot;
        this.output = output;
    }

    boolean expired(long now) {
        // The client listens for a minute. Later lines would show up in its chat.
        return now - start >= (subscribe ? 57_000_000_000L : 2_000_000_000L);
    }

    void refresh() {
        List<String> labels = snapshot.get();
        if (labels.equals(last)) return;
        String prefix = subscribe ? "SugarTab2: " : "SugarTab1: ";
        String line = prefix;
        int lines = 0;
        for (String label : labels) {
            if (line.length() + label.length() + 1 > 90) {
                output.accept(line);
                line = prefix;
                if (++lines >= 8) break;
            }
            line += (line.equals(prefix) ? "" : " ") + label;
        }
        if (!line.equals(prefix)) output.accept(line);
        output.accept(prefix + ".");
        last = List.copyOf(labels);
    }
}
