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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * RetroCommands for Beta 1.7.3, also as a part of RetroAPI. It takes over every command of the game.
 *
 * <p>Since 0.8 it has a command tree whose nodes decide who may use them. {@link Patches} makes them ask
 * here as well. Before that it had a list, and the server decided for it as it does for its own commands.</p>
 */
public final class RetroCommands {
    /** Not the id of the mod, as RetroAPI has the same commands. The Babric file calls them like this too. */
    private static final String MOD = "retrocommands";
    static final String TREE = "com/periut/retroapi/commands/RetroCommandManager";
    static final String REGISTRY = "com/periut/retrocommands/api/CommandRegistry";
    static final String NODE = "com/mojang/brigadier/tree/CommandNode";
    static final String DISPATCHER = "com/mojang/brigadier/CommandDispatcher";
    private static final String LIST = "com/periut/retrocommands/util/RetroChatUtil";
    private static final int OPERATOR = 4;

    private final Map<String, EarlyCommand> known = new ConcurrentHashMap<>();

    // since 0.8
    private Class<?> source;
    private Method manager;
    private Method dispatcher;
    private Method root;
    private Method children;
    private Method child;
    private Method nodeName;
    private Method redirect;
    private Method requirement;
    private Method player;
    private Method withLevel;
    private Method send;

    // before
    private Collection<?> list;
    private Method commandName;
    private Method needsPermissions;

    private RetroCommands() {}

    public static boolean isTreeHere(ClassLoader loader) {
        return loader.getResource(TREE + ".class") != null;
    }

    /** @return null if it isn't here */
    static RetroCommands find(ClassLoader loader) {
        boolean tree = isTreeHere(loader);
        if (!tree && loader.getResource(LIST + ".class") == null) {
            return null;
        }
        RetroCommands retro = new RetroCommands();
        try {
            if (tree) {
                retro.readTree(loader);
            } else {
                retro.readList(loader);
            }
            return retro;
        } catch (ReflectiveOperationException | LinkageError e) {
            Log.error("This version of RetroCommands or RetroAPI is unsupported. Its commands have no permissions, operators can use all of them.", e);
            return null;
        }
    }

    private void readTree(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> type = type(loader, TREE);
        this.manager = type.getMethod("getInstance");
        this.dispatcher = type.getMethod("getDispatcher");
        this.root = type(loader, DISPATCHER).getMethod("getRoot");
        Class<?> node = type(loader, NODE);
        this.children = node.getMethod("getChildren");
        this.child = node.getMethod("getChild", String.class);
        this.nodeName = node.getMethod("getName");
        this.redirect = node.getMethod("getRedirect");
        this.requirement = node.getMethod("getRequirement");
        this.source = type(loader, "com/periut/retroapi/commands/RetroCommandSource");
        this.player = this.source.getMethod("getPlayer");
        this.withLevel = this.source.getMethod("withLevel", int.class);
        for (Method method : type(loader, "com/periut/retroapi/commands/network/ServerCommandNetworking").getMethods()) {
            if (method.getName().equals("sendTree") && method.getParameterCount() == 1) {
                this.send = method;
            }
        }
    }

    private void readList(ClassLoader loader) throws ReflectiveOperationException {
        this.list = (Collection<?>) type(loader, LIST).getField("commands").get(null);
        Class<?> command = type(loader, "com/periut/retrocommands/api/Command");
        this.commandName = command.getMethod("name");
        this.needsPermissions = command.getMethod("needsPermissions");
    }

    private static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name.replace('/', '.'), true, loader);
    }

    /** If its commands ask for themselves, so that nobody has to look at what is typed. */
    public boolean isTree() {
        return this.list == null;
    }

    /** Which command it takes this line for, or null. */
    public EarlyCommand command(String line) {
        String[] words = line.split(" ");
        String name = words.length == 0 ? "" : words[0];
        for (EarlyCommand command : commands()) {
            if (command.name().equals(name)) {
                return command;
            }
        }
        return null;
    }

    Collection<EarlyCommand> commands() {
        List<EarlyCommand> commands = new ArrayList<>();
        if (isTree()) {
            Object root = root();
            for (Object node : root == null ? new ArrayList<>() : (Collection<?>) Game.call(this.children, root)) {
                commands.add(known((String) Game.call(this.nodeName, node), false));
            }
        } else {
            for (Object command : new ArrayList<>(this.list)) {
                String name = (String) Game.call(this.commandName, command);
                if (name != null) {
                    commands.add(known(name, !(Boolean) Game.call(this.needsPermissions, command)));
                }
            }
        }
        return commands;
    }

    private EarlyCommand known(String name, boolean forEveryone) {
        return this.known.computeIfAbsent(name, key -> new EarlyCommand(MOD, key, forEveryone));
    }

    private Object root() {
        Object manager = Game.call(this.manager, null);
        return manager == null ? null : Game.call(this.root, Game.call(this.dispatcher, manager));
    }

    boolean isSource(Object source) {
        return isTree() && this.source.isInstance(source);
    }

    /** @return the player who runs or completes a command, or null for the console */
    Object player(Object source) {
        return Game.call(this.player, source);
    }

    /**
     * A permission replaces the answer of a command, but only as far as it is about operators. A
     * command that is refused for another reason stays so, and so do its parts.
     *
     * @param answer what the node says
     */
    boolean canUse(boolean answer, Object node, Object source, Hooks.Engine engine) {
        if (!isSource(source)) {
            return answer; // another mod with such a tree
        }
        Object root = root();
        if (root == null || !isCommand(root, node)) {
            return answer;
        }
        Object target = Game.call(this.redirect, node); // for another name of the same command
        if (target == null || !isCommand(root, target)) {
            target = node;
        }
        Boolean permission = permission(target, source, engine);
        if (permission == null && target != node) {
            permission = permission(node, source, engine); // the game may have had it under this name
        }
        if (permission == null || !permission) {
            return permission == null && answer;
        }
        @SuppressWarnings("unchecked")
        Predicate<Object> requirement = (Predicate<Object>) Game.call(this.requirement, target);
        return answer || requirement.test(Game.call(this.withLevel, source, OPERATOR));
    }

    private Boolean permission(Object node, Object source, Hooks.Engine engine) {
        return engine.canUse(known((String) Game.call(this.nodeName, node), false), source);
    }

    private boolean isCommand(Object root, Object node) {
        return Game.call(this.child, root, Game.call(this.nodeName, node)) == node;
    }

    /** If the manual of a command must not be shown. */
    boolean isHidden(Object source, String name, Hooks.Engine engine) {
        Object root = root();
        Object node = root == null ? null : Game.call(this.child, root, name);
        return node != null && isSource(source) && !canUse(true, node, source, engine);
    }

    /** Players with the same mod know which commands they can use. */
    void update(Object player) {
        if (isTree() && this.send != null) {
            Game.call(this.send, null, player);
        }
    }
}
