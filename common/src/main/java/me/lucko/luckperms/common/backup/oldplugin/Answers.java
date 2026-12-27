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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * Decides what has to be set for each holder, so that LuckPerms gives the same answers as the old plugin.
 *
 * <p>LuckPerms takes the value of the closest holder that has the exact permission. Old plugins had other rules, for
 * instance that a wildcard of the player wins against a denial of their group. Wherever that makes a difference, the
 * old answer is set for the holder itself. As it does this for everything the holder has or inherits, wildcards
 * included, all other permissions get the same answer too.</p>
 *
 * @param <V> the values, permissions have true or false and info has texts
 */
final class Answers<V> {
    /** What the old plugin said. */
    private final BiFunction<OldHolder, String, V> old;
    /** What LuckPerms says if nobody has it, null if there is no value for that. */
    private final V none;

    private final Map<String, OldHolder> groups;
    /** The names of all groups, with parents before their children if there are no circles. */
    private final List<String> order = new ArrayList<>();
    private final Map<String, Map<String, V>> own = new HashMap<>();
    private Map<String, Inherited<V>> inherited;

    /** What a holder has, with everything from their parents. */
    private static final class Inherited<V> {
        final Map<String, V> values = new HashMap<>();
        /** Two parents say different things, so it would depend on their order. */
        final Set<String> unclear = new HashSet<>();

        /** @return if there was something new */
        boolean add(Inherited<V> parent, Set<String> own) {
            boolean added = false;
            for (Map.Entry<String, V> entry : parent.values.entrySet()) {
                V present = this.values.putIfAbsent(entry.getKey(), entry.getValue());
                added |= present == null;
                if (present != null && !present.equals(entry.getValue()) && !own.contains(entry.getKey())) {
                    this.unclear.add(entry.getKey());
                }
            }
            return added;
        }
    }

    /** @param own what the lists of a group are about */
    Answers(Map<String, OldHolder> groups, Map<String, Set<String>> own, V none, BiFunction<OldHolder, String, V> old) {
        this.groups = groups;
        this.old = old;
        this.none = none;
        for (String group : groups.keySet()) {
            addToOrder(group, new HashSet<>());
            this.own.put(group, ask(groups.get(group), own.get(group)));
        }

        Set<String> changed = new HashSet<>();
        do {
            this.inherited = inherit();
            changed.clear();
            for (String group : this.order) {
                if (this.groups.get(group).groups.stream().anyMatch(changed::contains)) {
                    changed.add(group); // look again when the parents are right
                } else if (correct(groups.get(group), this.own.get(group), this.inherited.get(group))) {
                    changed.add(group);
                }
            }
        } while (!changed.isEmpty());
    }

    private void addToOrder(String group, Set<String> children) {
        if (children.add(group) && !this.order.contains(group)) {
            for (String parent : this.groups.get(group).groups) {
                addToOrder(parent, children);
            }
            this.order.add(group);
        }
    }

    private Map<String, V> ask(OldHolder holder, Collection<String> permissions) {
        Map<String, V> answers = new LinkedHashMap<>();
        for (String permission : permissions) {
            V answer = this.old.apply(holder, permission);
            if (answer != null && !answer.equals(this.none)) {
                answers.put(permission, answer);
            }
        }
        return answers;
    }

    private Map<String, Inherited<V>> inherit() {
        Map<String, Inherited<V>> all = new HashMap<>();
        this.own.forEach((group, values) -> {
            Inherited<V> result = new Inherited<>();
            result.values.putAll(values);
            all.put(group, result);
        });
        boolean added;
        do {
            added = false;
            for (String group : this.order) {
                for (String parent : this.groups.get(group).groups) {
                    added |= all.get(group).add(all.get(parent), this.own.get(group).keySet());
                }
            }
        } while (added);
        return all;
    }

    /** @return if something was missing */
    private boolean correct(OldHolder holder, Map<String, V> own, Inherited<V> inherited) {
        boolean changed = false;
        for (Map.Entry<String, V> entry : inherited.values.entrySet()) {
            String permission = entry.getKey();
            if (own.containsKey(permission)) {
                continue;
            }
            V answer = this.old.apply(holder, permission);
            if (answer != null && (inherited.unclear.contains(permission) || !answer.equals(entry.getValue()))) {
                own.put(permission, answer);
                changed = true;
            }
        }
        return changed;
    }

    /** What to set for a group. */
    Map<String, V> group(String name) {
        return this.own.get(name);
    }

    /** What to set for a player. */
    Map<String, V> user(OldHolder user, Set<String> own) {
        Map<String, V> values = ask(user, own);
        if (own.isEmpty() && user.groups.size() < 2) {
            return values; // same as their group
        }
        Inherited<V> inherited = new Inherited<>();
        inherited.values.putAll(values);
        for (String group : user.groups) {
            inherited.add(this.inherited.get(group), values.keySet());
        }
        correct(user, values, inherited);
        return values;
    }
}
