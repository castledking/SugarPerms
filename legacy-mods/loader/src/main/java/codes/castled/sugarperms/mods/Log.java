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

import org.apache.logging.log4j.LogManager;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** The game has Log4j since 1.7. Older versions have their own log, though some mod loaders add Log4j to them. */
public final class Log {
    private static final String NAME = "LuckPerms";
    private static final boolean LOG4J = exists("org/apache/logging/log4j/LogManager");
    private static final boolean FORGE = exists("cpw/mods/fml/relauncher/FMLRelaunchLog");
    private static Logger logger;

    private Log() {}

    private static boolean exists(String type) {
        return Log.class.getClassLoader().getResource(type + ".class") != null;
    }

    public static boolean isLog4j() {
        return LOG4J;
    }

    /** The log of old versions. Only Forge shows the name of a logger there. */
    public static synchronized Logger java() {
        if (logger == null) {
            Logger created = Logger.getLogger(NAME);
            created.setParent(ofTheGame());
            if (!FORGE) {
                created.setFilter(line -> {
                    line.setMessage("[" + NAME + "] " + line.getMessage());
                    return true;
                });
            }
            logger = created;
        }
        return logger;
    }

    private static Logger ofTheGame() {
        boolean newer = java.util.logging.LogManager.getLogManager().getLogger("Minecraft-Server") != null;
        return Logger.getLogger(newer ? "Minecraft-Server" : "Minecraft");
    }

    /** Up to 1.4.7 the game only sets up its log after this mod started. Until then, something else prints its lines. */
    static void adjust() {
        if (ofTheGame().getHandlers().length == 0) {
            for (Handler handler : Logger.getLogger("").getHandlers()) {
                handler.setFormatter(new LikeTheGame());
            }
        }
    }

    private static final class LikeTheGame extends Formatter {
        @Override
        public String format(LogRecord line) {
            StringWriter text = new StringWriter();
            PrintWriter out = new PrintWriter(text);
            out.printf("%1$tF %1$tT [%2$s] %3$s%n", line.getMillis(), line.getLevel().getName(), formatMessage(line));
            if (line.getThrown() != null) {
                line.getThrown().printStackTrace(out);
            }
            return text.toString();
        }
    }

    public static void warn(String message, Throwable e) {
        if (LOG4J) {
            LogManager.getLogger(NAME).warn(message, e);
        } else {
            java().log(Level.WARNING, message, e);
        }
    }

    public static void error(String message, Throwable e) {
        if (LOG4J) {
            LogManager.getLogger(NAME).error(message, e);
        } else {
            java().log(Level.SEVERE, message, e);
        }
    }
}
