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
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The running game.
 *
 * <p>Uses reflection, so the same jar works with every version and loader. Members are found by
 * their types where that is unambiguous, and by {@link Names} otherwise.</p>
 */
public class Game {
    private static final int MAX_WRAPPERS = 8;
    private static final int LONGEST_REASON = 256;

    /** What the game takes as a line of chat. */
    public enum Chat {
        /** Up to 1.5.2: text with colour codes, cut off after 119 characters */
        SHORT,
        /** 1.6: text with colour codes */
        LONG,
        /** Since 1.7: JSON */
        COMPONENTS
    }

    private final Object server;
    private final ClassLoader loader;
    final Class<?> source;
    private final Class<?> command;
    private final Class<?> commands;
    final Class<?> player;
    final Class<?> players;
    private final Class<?> rcon;

    private final Method canUse;
    private final Method commandName;
    private final Method sourceName;
    private final Method sendText;
    private final Method readText;
    private final Method run;
    private final Method register;
    private final Method registered;
    private final Method refuse;
    private final Method addOp;
    private final Method removeOp;
    private final Method playerProfile;
    private final Method profileId;
    private final Method profileName;
    /** The profile, or before 1.7 the name. */
    private final Field loginProfile;
    private final Chat chat;
    private final Field dimension;
    private final Field locale;
    private final Field gameModeHolder;
    private final Method gameMode;

    /** The field in which a source or a command that stands in for another one keeps it. */
    private final Map<Class<?>, Field[]> wrapped = new ConcurrentHashMap<>();

    public Game(Names names, Object server) throws ReflectiveOperationException {
        this.server = server;
        this.loader = server.getClass().getClassLoader();
        this.source = type(names, "source");
        boolean early = names.isEarly();
        this.command = early ? null : type(names, "command");
        this.commands = early ? null : type(names, "commands");
        this.player = type(names, "player");
        this.players = type(names, "players");
        this.rcon = early && !exists(names, "rcon") ? null : type(names, "rcon"); // since 1.0
        Class<?> login = type(names, "login");
        // Before 1.7, players only have a name.
        Field loginName = anyField(names, login, "login.name");
        Class<?> profile = loginName != null ? null : Class.forName("com.mojang.authlib.GameProfile", false, this.loader);

        this.canUse = early ? null : named(this.command, names.all("command.canUse"));
        this.commandName = early ? null : find(this.command, String.class, false);
        this.sourceName = find(this.source, String.class, false);
        Class<?> text = loginName != null && !exists(names, "text") ? null : type(names, "text");
        this.chat = text == null ? Chat.SHORT : loginName != null ? Chat.LONG : Chat.COMPONENTS;
        if (this.chat != Chat.COMPONENTS) {
            Log.adjust();
        }
        this.sendText = find(this.source, void.class, false, text == null ? String.class : text);
        this.readText = text == null ? null : this.chat == Chat.LONG ? named(text, names.all("text.literal"))
                : find(type(names, "serializer"), text, true, String.class);
        this.run = early ? null : either(this.commands, new Class<?>[]{int.class, void.class}, this.source, String.class);
        this.register = early ? null : find(this.commands, this.command, false, this.command);
        this.registered = early ? null : find(this.commands, Map.class, false);
        this.refuse = named(login, names.all("login.disconnect"));
        this.addOp = named(this.players, names.all("players.op"));
        this.removeOp = named(this.players, names.all("players.deop"));
        this.playerProfile = profile == null ? null : find(this.player, profile, false);
        this.profileId = profile == null ? null : accessible(profile.getMethod("getId"));
        this.profileName = profile == null ? null : accessible(profile.getMethod("getName"));
        this.loginProfile = profile == null ? loginName : field(login, profile);
        Field dimension = null;
        for (Class<?> type = this.player; type != null && dimension == null; type = type.getSuperclass()) {
            dimension = anyField(names, type, "entity.dimension");
        }
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.locale = onlyField(this.player, String.class);

        Field holder = null;
        Method mode = null;
        for (Field candidate : this.player.getDeclaredFields()) {
            // The server is in here too, with the mode for new players.
            mode = Modifier.isStatic(candidate.getModifiers()) || candidate.getType().isInstance(server)
                    ? null : gameModeGetter(candidate.getType());
            if (mode != null) {
                holder = accessible(candidate);
                break;
            }
        }
        this.gameModeHolder = holder;
        this.gameMode = mode;
    }

    // the server

    public ClassLoader loader() {
        return this.loader;
    }

    public Object server() {
        return this.server;
    }

    Object part(Class<?> type) {
        for (Class<?> owner = this.server.getClass(); owner != null; owner = owner.getSuperclass()) {
            for (Field field : owner.getDeclaredFields()) {
                if (!field.getType().isPrimitive() && !Modifier.isStatic(field.getModifiers())) {
                    Object value = get(accessible(field), this.server);
                    if (type.isInstance(value)) {
                        return value;
                    }
                }
            }
        }
        throw new IllegalStateException("The server has no " + type.getName());
    }

    // commands

    /** The body of a command. */
    public interface Body {
        void run(Object source, String[] args);

        List<String> suggest(Object source, String[] args);

        boolean canUse(Object source);
    }

    public Object register(String name, List<String> aliases, Body body) {
        Object proxy = Proxy.newProxyInstance(this.loader, new Class<?>[]{this.command}, (self, method, args) -> {
            Class<?> returns = method.getReturnType();
            int count = args == null ? 0 : args.length;
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "equals": return self == args[0];
                    case "hashCode": return System.identityHashCode(self);
                    default: return "SugarPerms command " + name;
                }
            } else if (returns == String.class) {
                return count == 0 ? name : "/" + name;
            } else if (returns == List.class) {
                return count == 0 ? aliases : body.suggest(argument(args, this.source), argument(args, String[].class));
            } else if (returns == void.class) {
                body.run(argument(args, this.source), argument(args, String[].class));
                return null;
            } else if (returns == int.class) {
                return name.compareTo(this.command.isInstance(args[0]) ? commandName(args[0]) : "");
            } else if (returns == boolean.class && count > 0 && this.source.isAssignableFrom(method.getParameterTypes()[count - 1])) {
                return body.canUse(argument(args, this.source));
            }
            return returns == boolean.class ? false : null; // no argument is the name of a player
        });
        call(this.register, part(this.commands), proxy);
        return proxy;
    }

    /**
     * The last argument of a type. Since Minecraft 1.9 the server comes before the sender, and is a
     * sender itself. Taking that one would give every player the rights of the console.
     */
    @SuppressWarnings("unchecked")
    private static <T> T argument(Object[] args, Class<T> type) {
        for (int i = args.length - 1; i >= 0; i--) {
            if (type.isInstance(args[i])) {
                return (T) args[i];
            }
        }
        return null;
    }

    public Collection<?> commands() {
        return ((Map<?, ?>) call(this.registered, part(this.commands))).values();
    }

    public String commandName(Object command) {
        return (String) call(this.commandName, command);
    }

    /** Some mods put every command into one of their own, to have a say in it. This is the one inside. */
    public Object originalCommand(Object command) {
        String name = commandName(command);
        for (int i = 0; i < MAX_WRAPPERS; i++) {
            Object inner = behind(command, this.command);
            // a command can also keep others, for example its parent or a part of itself
            if (inner == null || !Objects.equals(name, commandName(inner))) {
                break;
            }
            command = inner;
        }
        return command;
    }

    /** What the game itself says. */
    public boolean canUse(Object command, Object server, Object source) {
        return (Boolean) (this.canUse.getParameterTypes().length == 1
                ? call(this.canUse, command, source)
                : call(this.canUse, command, server, source));
    }

    public void run(Object source, String line) {
        call(this.run, part(this.commands), source, line);
    }

    // everything that can send a command

    public boolean isConsole(Object source) {
        return source == this.server || this.rcon != null && this.rcon.isInstance(source);
    }

    /**
     * The player who is responsible for a command, or null.
     *
     * <p>/execute and functions stand in for the one who started them, and have as few rights.</p>
     */
    public Object playerBehind(Object source) {
        for (int i = 0; i < MAX_WRAPPERS && source != null; i++) {
            if (this.player.isInstance(source)) {
                return source;
            }
            source = behind(source, this.source);
        }
        return null;
    }

    private Object behind(Object wrapper, Class<?> kind) {
        Field[] inner = this.wrapped.computeIfAbsent(wrapper.getClass(), type -> {
            for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
                for (Field field : owner.getDeclaredFields()) {
                    if (field.getType() == kind && !Modifier.isStatic(field.getModifiers())) {
                        return new Field[]{accessible(field)};
                    }
                }
            }
            return new Field[0];
        });
        return inner.length == 0 ? null : get(inner[0], wrapper);
    }

    /** The profile of {@link #playerBehind}, or null. A profile is its own. */
    public Object profileBehind(Object source) {
        if (this.playerProfile == null ? source instanceof String : this.playerProfile.getReturnType().isInstance(source)) {
            return source;
        }
        Object player = playerBehind(source);
        return player == null ? null : profile(player);
    }

    public String sourceName(Object source) {
        return (String) call(this.sourceName, source);
    }

    public Chat chat() {
        return this.chat;
    }

    /** @param line in the form of {@link #chat()} */
    public void send(Object source, String line) {
        call(this.sendText, source, text(line));
    }

    private Object text(String line) {
        if (this.chat == Chat.SHORT) {
            return line;
        }
        // For JSON, the game has a strict and a lenient reader. The strict one wants an object, also for plain text.
        return call(this.readText, null, this.chat == Chat.COMPONENTS && line.startsWith("\"") ? "{\"text\":" + line + "}" : line);
    }

    // players

    /** Stands for the account. Before 1.7 this is only the name. */
    public Object profile(Object player) {
        return this.playerProfile == null ? sourceName(player) : call(this.playerProfile, player);
    }

    public Object loginProfile(Object handler) {
        return get(this.loginProfile, handler);
    }

    public String name(Object profile) {
        return this.profileName == null ? (String) profile : (String) call(this.profileName, profile);
    }

    /** The id the game uses for this player too. Without an account, it is made from the name. */
    public UUID id(Object profile) {
        Object id = this.profileId == null ? null : call(this.profileId, profile);
        if (id instanceof UUID) {
            return (UUID) id;
        }
        // text before 1.7.6
        if (id != null) {
            String digits = id.toString().replace("-", "");
            if (digits.matches("[0-9a-fA-F]{32}")) {
                return new UUID(Long.parseUnsignedLong(digits.substring(0, 16), 16), Long.parseUnsignedLong(digits.substring(16), 16));
            }
        }
        return idWithoutAccount(name(profile));
    }

    private static UUID idWithoutAccount(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** The id of someone who isn't here, or null if this server verifies accounts and those have one. */
    public UUID idFromName(String name) {
        if (this.profileId != null) {
            Properties properties = new Properties();
            try (InputStream in = Files.newInputStream(Paths.get("server.properties"))) {
                properties.load(in);
            } catch (IOException e) {
                return null;
            }
            if (!properties.getProperty("online-mode", "true").trim().equalsIgnoreCase("false")) {
                return null;
            }
        }
        return idWithoutAccount(name);
    }

    public void refuse(Object handler, String json, String plain) {
        if (this.refuse.getParameterTypes()[0] != String.class) {
            call(this.refuse, handler, text(json));
        } else {
            // an old client can't read more
            call(this.refuse, handler, this.chat == Chat.COMPONENTS ? plain : plain.substring(0, Math.min(plain.length(), LONGEST_REASON)));
        }
    }

    public int dimension(Object player) {
        return (Integer) get(this.dimension, player);
    }

    /** survival, creative and so on, or null */
    public String gameMode(Object player) {
        Object holder = this.gameModeHolder == null ? null : get(this.gameModeHolder, player);
        Enum<?> mode = holder == null ? null : (Enum<?>) call(this.gameMode, holder);
        return mode == null ? null : mode.name().toLowerCase(Locale.ROOT);
    }

    /** For example en_US, or null */
    public String locale(Object player) {
        String locale = this.locale == null ? null : (String) get(this.locale, player);
        return locale != null && locale.matches("[a-z]{2,3}_[a-zA-Z]{2,3}") ? locale : null;
    }

    public void setOp(Object player, boolean op) {
        Method method = op ? this.addOp : this.removeOp;
        Object profile = profile(player);
        call(method, part(this.players), method.getParameterTypes()[0] == String.class ? name(profile) : profile);
    }

    // reflection

    Class<?> type(Names names, String key) throws ClassNotFoundException {
        ClassNotFoundException missing = null;
        for (String name : names.all(key)) {
            try {
                return Class.forName(name.replace('/', '.'), false, this.loader);
            } catch (ClassNotFoundException e) {
                missing = e;
            }
        }
        throw missing;
    }

    boolean exists(Names names, String key) {
        if (names.any(key).length == 0) {
            return false;
        }
        try {
            return type(names, key) != null;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** @return null if this version doesn't have it */
    static Field anyField(Names names, Class<?> owner, String key) {
        for (String name : names.any(key)) {
            try {
                return accessible(owner.getDeclaredField(name));
            } catch (NoSuchFieldException e) {
                // the next one
            }
        }
        return null;
    }

    private static Method either(Class<?> owner, Class<?>[] returns, Class<?>... parameters) throws NoSuchMethodException {
        NoSuchMethodException missing = null;
        for (Class<?> type : returns) {
            try {
                return find(owner, type, false, parameters);
            } catch (NoSuchMethodException e) {
                missing = e;
            }
        }
        throw missing;
    }

    static Method named(Class<?> owner, String... names) throws NoSuchMethodException {
        for (String name : names) {
            for (Method method : owner.getDeclaredMethods()) {
                if (method.getName().equals(name)) {
                    return accessible(method);
                }
            }
        }
        throw new NoSuchMethodException(owner.getName() + " has no " + String.join(" or ", names));
    }

    /** Java lists methods in a different order on each start. If two fit, it still has to be the same one every time. */
    static Method find(Class<?> owner, Class<?> returns, boolean isStatic, Class<?>... parameters) throws NoSuchMethodException {
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            Method found = null;
            for (Method method : type.getDeclaredMethods()) {
                if (method.getReturnType() == returns && !method.isSynthetic() && Modifier.isStatic(method.getModifiers()) == isStatic
                        && Arrays.equals(method.getParameterTypes(), parameters)
                        && (found == null || method.getName().compareTo(found.getName()) < 0)) {
                    found = method;
                }
            }
            if (found != null) {
                return accessible(found);
            }
        }
        throw new NoSuchMethodException(owner.getName() + " has no method from " + Arrays.toString(parameters) + " to " + returns.getName());
    }

    static Field field(Class<?> owner, Class<?> type) throws NoSuchFieldException {
        for (Field field : owner.getDeclaredFields()) {
            if (field.getType() == type) {
                return accessible(field);
            }
        }
        throw new NoSuchFieldException(owner.getName() + " has no " + type.getName());
    }

    private static Field onlyField(Class<?> owner, Class<?> type) {
        Field found = null;
        for (Field field : owner.getDeclaredFields()) {
            if (field.getType() == type && !Modifier.isStatic(field.getModifiers())) {
                if (found != null) {
                    return null;
                }
                found = accessible(field);
            }
        }
        return found;
    }

    /** The game modes are an enum, and enums keep the names of their values. */
    private static Method gameModeGetter(Class<?> holder) {
        if (holder.isPrimitive() || holder.getName().startsWith("java.")) {
            return null;
        }
        for (Method method : holder.getDeclaredMethods()) {
            Class<?> type = method.getReturnType();
            if (type.isEnum() && method.getParameterTypes().length == 0 && !Modifier.isStatic(method.getModifiers())) {
                for (Object value : type.getEnumConstants()) {
                    if (((Enum<?>) value).name().equals("SURVIVAL")) {
                        return accessible(method);
                    }
                }
            }
        }
        return null;
    }

    private static <T extends java.lang.reflect.AccessibleObject> T accessible(T member) {
        member.setAccessible(true);
        return member;
    }

    static Object get(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static void set(Field field, Object owner, Object value) {
        try {
            field.set(owner, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object call(Method method, Object owner, Object... args) {
        try {
            return method.invoke(owner, args);
        } catch (InvocationTargetException e) {
            throw Game.<RuntimeException>unchecked(e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The game has to see its own exceptions, such as "player not found". */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable e) throws T {
        throw (T) e;
    }
}
