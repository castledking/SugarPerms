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

import me.lucko.luckperms.common.loader.JarInJarClassLoader;
import me.lucko.luckperms.common.loader.LoaderBootstrap;
import org.apache.logging.log4j.LogManager;

/** Called by the patched game, see {@link Patches}. */
public final class Hooks {
    private static final String ENGINE_JAR = "luckperms-legacymods.jarinjar";
    private static final String ENGINE_CLASS = "codes.castled.sugarperms.mods.engine.ModsBootstrap";
    private static final String NOT_LOADED = "The permissions of this server couldn't be loaded. Its log says why.";

    /** What the engine does with these calls. It has its own class loader, so only this is shared. */
    public interface Engine extends LoaderBootstrap {
        void tick();

        /** @return true if the player has to wait or was turned away */
        boolean login(Object handler);

        void join(Object player);

        void respawn(Object player);

        void quit(Object player);

        /** @return null if there is no permission for or against it */
        Boolean canUse(Object command, Object source);

        /** @return null if this isn't set for the player, or the player isn't online */
        Boolean check(Object profile, String permission);

        /** @return a value of the player's meta data, or null */
        String option(Object profile, String key);

        void discovered(String permission);
    }

    private static Names names;
    private static Mods mods;
    private static volatile Game game;
    private static volatile Engine engine;

    private Hooks() {}

    /** Called by the entry point, before the game is loaded. */
    public static void install(Names names, Mods mods) {
        Hooks.names = names;
        Hooks.mods = mods;
    }

    public static Mods mods() {
        return mods;
    }

    public static Engine engine() {
        return engine;
    }

    public static void start(Object server) {
        try {
            game = new Game(names, server);
            JarInJarClassLoader loader = new JarInJarClassLoader(Hooks.class.getClassLoader(), ENGINE_JAR);
            Engine starting = (Engine) loader.instantiatePlugin(ENGINE_CLASS, Game.class, game);
            starting.onLoad();
            starting.onEnable();
            engine = starting;
        } catch (Throwable e) {
            LogManager.getLogger("LuckPerms").error("SugarPerms didn't start. Nobody can join, because their permissions are unknown.", e);
            return;
        }
        // Whatever is wrong with the APIs of other mods, the server has to go on.
        try {
            mods.provide(game.loader());
        } catch (Throwable e) {
            LogManager.getLogger("LuckPerms").error("Unable to answer the permission API of other mods", e);
        }
    }

    public static void tick() {
        Engine current = engine;
        if (current != null) {
            current.tick();
        }
    }

    /** The game may call this several times. */
    public static synchronized void stop() {
        Engine current = engine;
        engine = null;
        if (current != null) {
            current.onDisable();
        }
    }

    public static boolean login(Object handler) {
        Engine current = engine;
        if (current != null) {
            return current.login(handler);
        }
        if (game != null) {
            game.refuse(handler, "{\"text\":\"" + NOT_LOADED + "\"}", NOT_LOADED);
        }
        return true;
    }

    public static void join(Object player) {
        Engine current = engine;
        if (current != null) {
            current.join(player);
        }
    }

    public static void respawn(Object player) {
        Engine current = engine;
        if (current != null && player != null) {
            current.respawn(player);
        }
    }

    public static void quit(Object player) {
        Engine current = engine;
        if (current != null) {
            current.quit(player);
        }
    }

    /**
     * For the permission APIs of other mods.
     *
     * @param source a player, a profile or something that runs a command for a player
     * @return null if nobody set this permission, or if it isn't about a player who is online
     */
    public static Boolean check(Object source, String permission) {
        Engine current = engine;
        Object profile = current == null ? null : game.profileBehind(source);
        return profile == null ? null : current.check(profile, permission);
    }

    /** As above, for a value of the player's meta data. */
    public static String option(Object source, String key) {
        Engine current = engine;
        Object profile = current == null ? null : game.profileBehind(source);
        return profile == null ? null : current.option(profile, key);
    }

    /** A mod told Forge about a permission. */
    public static void discovered(Object permission) {
        Engine current = engine;
        if (current != null && permission != null) {
            current.discovered((String) permission);
        }
    }

    /** Before Minecraft 1.9 */
    public static boolean canUse(Object command, Object source) {
        return canUse(command, null, source);
    }

    public static boolean canUse(Object command, Object server, Object source) {
        Engine current = engine;
        Boolean answer = current == null ? null : current.canUse(command, source);
        return answer != null ? answer : game.canUse(command, server, source);
    }
}
