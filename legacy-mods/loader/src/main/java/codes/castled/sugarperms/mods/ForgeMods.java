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

import java.io.File;
import java.lang.reflect.Method;
import java.security.CodeSource;
import java.util.List;
import java.util.Locale;

/** Forge moved to another package in Minecraft 1.8, so this uses reflection. */
public final class ForgeMods implements Mods {
    private static final String[] PACKAGES = {"net.minecraftforge.fml.", "cpw.mods.fml."};

    @Override
    public boolean isForge() {
        return true;
    }

    @Override
    public String loaderName() {
        return "Forge";
    }

    @Override
    public String gameVersion() {
        try {
            return (String) ((Object[]) type("relauncher.FMLInjectionData").getMethod("data").invoke(null))[4];
        } catch (ReflectiveOperationException e) {
            return "unknown";
        }
    }

    @Override
    public void provide(ClassLoader loader) {
    }

    @Override
    public String owner(Object command) {
        Class<?> type = command.getClass();
        CodeSource source = type.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return null;
        }
        String location = source.getLocation().toString();
        String best = null;
        int bestMatch = -1;
        try {
            Class<?> loader = type("common.Loader");
            Class<?> container = type("common.ModContainer");
            Method file = container.getMethod("getSource");
            Method main = container.getMethod("getMod");
            Method id = container.getMethod("getModId");
            for (Object mod : (List<?>) loader.getMethod("getActiveModList").invoke(loader.getMethod("instance").invoke(null))) {
                File jar = (File) file.invoke(mod);
                if (jar == null || !location.contains(jar.toURI().toString())) {
                    continue;
                }
                // several mods can share a jar, so take the one with the closest package
                Object instance = main.invoke(mod);
                int match = instance == null ? 0 : commonStart(instance.getClass().getName(), type.getName());
                if (match > bestMatch) {
                    bestMatch = match;
                    best = ((String) id.invoke(mod)).toLowerCase(Locale.ROOT);
                }
            }
        } catch (ReflectiveOperationException e) {
            return null;
        }
        return best;
    }

    private static int commonStart(String a, String b) {
        int i = 0;
        while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        ClassNotFoundException missing = null;
        for (String prefix : PACKAGES) {
            try {
                return Class.forName(prefix + name, true, ForgeMods.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                missing = e;
            }
        }
        throw missing;
    }
}
