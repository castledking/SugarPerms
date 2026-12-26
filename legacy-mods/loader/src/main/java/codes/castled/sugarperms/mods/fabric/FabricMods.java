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

package codes.castled.sugarperms.mods.fabric;

import codes.castled.sugarperms.mods.Mods;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.lang.reflect.Field;

/** Fabric Loader and Quilt Loader */
final class FabricMods implements Mods {
    @Override
    public boolean isForge() {
        return false;
    }

    @Override
    public String loaderName() {
        return FabricLoader.getInstance().isModLoaded("quilt_loader") ? "Quilt" : "Fabric";
    }

    @Override
    public String gameVersion() {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .map(game -> game.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
    }

    @Override
    public void provide(ClassLoader loader) {
        FabricPermissions.install(loader);
    }

    @Override
    public String owner(Object command) {
        // Legacy Fabric API has a class of its own for commands. The mod is behind these fields.
        for (String field : new String[]{"mapping", "callable", "executor"}) {
            command = inside(command, field);
        }
        // a lambda is named after the class it is written in
        String file = command.getClass().getName().replaceFirst("\\$\\$Lambda.*", "").replace('.', '/') + ".class";
        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            if (mod.findPath(file).isPresent()) {
                return mod.getMetadata().getId();
            }
        }
        return null;
    }

    private static Object inside(Object owner, String name) {
        if (owner.getClass().getName().startsWith("net.legacyfabric.fabric.")) {
            try {
                Field field = owner.getClass().getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(owner);
                return value == null ? owner : value;
            } catch (ReflectiveOperationException e) {
                // another kind of command
            }
        }
        return owner;
    }
}
