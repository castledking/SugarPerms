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

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A command of Minecraft up to 1.2.5. They have no objects there, only a long chain of comparisons. */
public final class EarlyCommand {
    /** In the order in which the game compares them. */
    static final List<EarlyCommand> KNOWN = new CopyOnWriteArrayList<>();

    private final String text;
    private final boolean prefix;
    private final boolean forEveryone;
    private final String name;
    private final String mod;

    private EarlyCommand(String text, boolean prefix, boolean forEveryone) {
        this.text = text;
        this.prefix = prefix;
        this.forEveryone = forEveryone;
        this.name = text.equals("?") ? "help" : text.trim();
        this.mod = null;
    }

    /** A command of a mod that takes over all commands. */
    EarlyCommand(String mod, String name, boolean forEveryone) {
        this.text = name;
        this.prefix = false;
        this.forEveryone = forEveryone;
        this.name = name;
        this.mod = mod;
    }

    public String name() {
        return this.name;
    }

    /** The mod it belongs to, or null for the game itself. */
    public String mod() {
        return this.mod;
    }

    /** The command of the game that this one of a mod stands in for, or null. */
    public EarlyCommand original() {
        if (this.mod != null) {
            for (EarlyCommand command : KNOWN) {
                if (command.name.equals(this.name)) {
                    return command;
                }
            }
        }
        return null;
    }

    /** If the game lets every player use this, and not only operators. */
    public boolean isForEveryone() {
        return this.forEveryone;
    }

    /** Finds the comparisons in the method that has them. */
    static void read(MethodNode method, boolean forEveryone) {
        for (AbstractInsnNode at : method.instructions.toArray()) {
            AbstractInsnNode next = at.getNext();
            if (at instanceof LdcInsnNode && ((LdcInsnNode) at).cst instanceof String && next instanceof MethodInsnNode) {
                String text = (String) ((LdcInsnNode) at).cst;
                String comparison = ((MethodInsnNode) next).name;
                boolean prefix = comparison.equals("startsWith");
                if (prefix || comparison.equals("equalsIgnoreCase")) {
                    KNOWN.add(new EarlyCommand(text.startsWith("/") ? text.substring(1) : text, prefix, forEveryone));
                }
            }
        }
    }

    /** Which command the game takes a line for. Up to 1.1 this isn't always the first word: "stopwatch" is "stop". */
    static EarlyCommand find(String line, boolean forEveryone) {
        for (EarlyCommand command : KNOWN) {
            if (command.forEveryone == forEveryone && command.matches(line)) {
                return command;
            }
        }
        return null;
    }

    private boolean matches(String line) {
        // exactly what the game does, so that no other spelling gets around a permission
        String[] words = line.split(" ");
        return this.prefix ? line.toLowerCase().startsWith(this.text) : words.length > 0 && words[0].equalsIgnoreCase(this.text);
    }
}
