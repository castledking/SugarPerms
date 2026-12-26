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

package codes.castled.sugarperms.mods.forge;

import net.minecraft.launchwrapper.ITweaker;
import net.minecraft.launchwrapper.Launch;
import net.minecraft.launchwrapper.LaunchClassLoader;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.ClassReader;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.AbstractList;
import java.util.List;

/**
 * Entry point on Forge.
 *
 * <p>A tweaker instead of a core plugin, because its interface is the same in all versions. It must
 * stay alone in this package: the launcher loads the package outside of the mods' class loader.</p>
 */
public final class ForgeTweaker implements ITweaker {
    /**
     * Forge for 1.7.2 sorts the list of tweakers while the launcher goes through it. Since Java 8 an
     * ArrayList doesn't allow that, and the server doesn't start. A view of the list sorts by setting
     * each entry, which is allowed.
     */
    @SuppressWarnings("unchecked")
    public ForgeTweaker() {
        List<Object> tweakers = (List<Object>) Launch.blackboard.get("Tweaks");
        Launch.blackboard.put("Tweaks", new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                return tweakers.get(index);
            }

            @Override
            public Object set(int index, Object tweaker) {
                return tweakers.set(index, tweaker);
            }

            @Override
            public void add(int index, Object tweaker) {
                tweakers.add(index, tweaker);
            }

            @Override
            public Object remove(int index) {
                return tweakers.remove(index);
            }

            @Override
            public int size() {
                return tweakers.size();
            }
        });
    }

    @Override
    public void acceptOptions(List<String> args, File gameDir, File assetsDir, String profile) {
    }

    @Override
    public void injectIntoClassLoader(LaunchClassLoader loader) {
        if (loader.getResource("net/minecraft/client/main/Main.class") != null) {
            return; // only for servers
        }
        if (loader.getResource("org/bukkit/Bukkit.class") != null) {
            LogManager.getLogger("LuckPerms").error("This server runs Bukkit plugins too. "
                    + "Put SugarPerms-Bukkit-Legacy into its plugins folder and remove this file from mods.");
            return;
        }
        loader.addTransformerExclusion("codes.castled.sugarperms.");
        loader.addTransformerExclusion("me.lucko.luckperms.");
        loader.addTransformerExclusion("net.luckperms.api.");
        loader.registerTransformer("codes.castled.sugarperms.mods.ForgeTransformer");
        try {
            listAsMod(loader);
        } catch (Exception e) { // no reason to stop the server
            LogManager.getLogger("LuckPerms").warn("Mods that look for LuckPerms won't find it", e);
        }
    }

    /** Forge doesn't look for mods in a file with a tweaker, unless the tweaker asks for it. */
    @SuppressWarnings("unchecked")
    private static void listAsMod(LaunchClassLoader loader) throws Exception {
        try (InputStream mod = loader.getResourceAsStream("codes/castled/sugarperms/mods/ForgeMod.class")) {
            new ClassReader(mod);
        } catch (IllegalArgumentException e) {
            return; // Forge for 1.7.2 can't read mods for Java 8
        }
        Class<?> manager;
        Method ignored;
        try {
            manager = Class.forName("net.minecraftforge.fml.relauncher.CoreModManager", true, loader);
            ignored = manager.getMethod("getIgnoredMods");
        } catch (ClassNotFoundException e) {
            manager = Class.forName("cpw.mods.fml.relauncher.CoreModManager", true, loader);
            ignored = manager.getMethod("getLoadedCoremods");
        }
        String file = new File(ForgeTweaker.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getName();
        ((List<String>) ignored.invoke(null)).remove(file);
        ((List<String>) manager.getMethod("getReparseableCoremods").invoke(null)).add(file);
    }

    @Override
    public String getLaunchTarget() {
        return null; // never the main tweaker
    }

    @Override
    public String[] getLaunchArguments() {
        return new String[0];
    }
}
