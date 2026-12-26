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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Minecraft up to 1.2.5.
 *
 * <p>Commands are a part of the server. A player isn't a command source, only their connection is.</p>
 */
public final class EarlyGame extends Game {
    private static final int LONGEST_REASON = 100;

    private final Class<?> connection;
    private final Field connectionOfPlayer;
    private final Field playerOfConnection;
    private final Field playerName;
    private final Method queue;
    private final Method isOp;
    private final Field loginPacket;
    private final Field modeHolder;
    private final Method mode;
    private final RetroCommands retro;
    private final Map<Object, Object> waiting = new WeakHashMap<>(); // server thread only

    EarlyGame(Names names, Object server) throws ReflectiveOperationException {
        super(names, server);
        this.connection = type(names, "play");
        this.connectionOfPlayer = field(this.player, this.connection);
        this.playerOfConnection = field(this.connection, this.player);
        this.playerName = anyField(names, type(names, "human"), "human.name");
        this.queue = find(server.getClass(), void.class, false, String.class, this.source);
        this.isOp = named(this.players, names.all("players.isOp"));
        Class<?> login = type(names, "login");
        this.loginPacket = field(login, named(login, names.all("login.accept")).getParameterTypes()[0]);
        Class<?> holder = type(names, "mode");
        this.modeHolder = field(this.player, holder);
        Method mode = null;
        try {
            mode = named(holder, names.all("mode.get"));
        } catch (NoSuchMethodException e) {
            // there is only one mode before Beta 1.8
        }
        this.mode = mode;
        this.retro = RetroCommands.find(loader());
    }

    // logging in

    /**
     * Later versions ask in every tick if a player may come in now. These only do it once, so they
     * have to be told to ask again.
     */
    void askAgain(Object handler, Object packet) {
        this.waiting.put(handler, packet);
    }

    void tick() {
        this.waiting.forEach((handler, packet) -> set(this.loginPacket, handler, packet));
        this.waiting.clear();
    }

    @Override
    public void refuse(Object handler, String json, String plain) {
        super.refuse(handler, json, plain.substring(0, Math.min(plain.length(), LONGEST_REASON)));
    }

    // commands

    /** Null if it isn't here. */
    public RetroCommands retro() {
        return this.retro;
    }

    /** Which command the game takes this line for, or null. */
    public EarlyCommand command(String line, boolean forEveryone) {
        return EarlyCommand.find(line, forEveryone);
    }

    @Override
    public Collection<?> commands() {
        Map<String, EarlyCommand> commands = new LinkedHashMap<>();
        EarlyCommand.KNOWN.forEach(command -> commands.putIfAbsent(command.name(), command));
        List<EarlyCommand> all = new ArrayList<>(commands.values());
        if (this.retro != null) {
            all.addAll(this.retro.commands());
        }
        return all;
    }

    Object sourceOf(Object queued) {
        return get(inside(queued, this.source), queued);
    }

    String lineOf(Object queued) {
        return (String) get(inside(queued, String.class), queued);
    }

    private static Field inside(Object queued, Class<?> type) {
        try {
            return field(queued.getClass(), type);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    /** There is nothing to register it with. {@link Hooks} passes on what is typed. */
    @Override
    public Object register(String name, List<String> aliases, Body body) {
        return body;
    }

    @Override
    public String commandName(Object command) {
        return ((EarlyCommand) command).name();
    }

    @Override
    public Object originalCommand(Object command) {
        return command;
    }

    /** The server does it in the next tick, without asking if the source may. */
    @Override
    public void run(Object source, String line) {
        call(this.queue, server(), line, connection(source));
    }

    // players

    private Object connection(Object source) {
        return this.player.isInstance(source) ? get(this.connectionOfPlayer, source) : source;
    }

    @Override
    public Object playerBehind(Object source) {
        if (this.retro != null && this.retro.isSource(source)) {
            return this.retro.player(source);
        }
        return this.connection.isInstance(source) ? get(this.playerOfConnection, source) : super.playerBehind(source);
    }

    @Override
    public void send(Object source, String line) {
        Object connection = connection(source);
        if (connection != null) {
            super.send(connection, line);
        }
    }

    @Override
    public Object profile(Object player) {
        return get(this.playerName, player);
    }

    /** Tells a player which commands they can use now. The game itself has nothing like that. */
    public void updateCommands(Object player) {
        if (this.retro != null) {
            this.retro.update(player);
        }
    }

    public boolean isOp(Object player) {
        return (Boolean) call(this.isOp, part(this.players), profile(player));
    }

    @Override
    public String gameMode(Object player) {
        return this.mode == null ? null : (Integer) call(this.mode, get(this.modeHolder, player)) == 1 ? "creative" : "survival";
    }
}
