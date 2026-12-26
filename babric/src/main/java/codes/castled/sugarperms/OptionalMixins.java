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

package codes.castled.sugarperms;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

public final class OptionalMixins implements IMixinConfigPlugin {
    public void onLoad(String pkg) {}
    public String getRefMapperConfig() { return null; }
    public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin.endsWith(".ClaimsMixin")) {
            var claims = FabricLoader.getInstance().getModContainer("griefprevention3d");
            if (claims.isEmpty()) return false;
            // By shape, not by version: a skipped hook means denials do nothing.
            if (has(claims.get(), "com/griefprevention/historical/HistoricalServer", "execute", "(Lnet/minecraft/class_69;III[Ljava/lang/String;)V")
                    && has(claims.get(), "com/griefprevention/legacy/LegacyCommands", "staffPermission", "([Ljava/lang/String;)Ljava/lang/String;")) return true;
            System.err.println("[SugarPerms] Unsupported GriefPrevention3D " + claims.get().getMetadata().getVersion().getFriendlyString()
                    + ": griefprevention.* permissions have NO effect on its commands");
            return false;
        }
        if (!mixin.contains(".Retro")) return true;
        var loader = FabricLoader.getInstance();
        var mod = loader.getModContainer("retroapi").or(() -> loader.getModContainer("retrocommands"));
        if (mod.isEmpty()) return false;
        var meta = mod.get().getMetadata();
        String version = meta.getVersion().getFriendlyString();
        boolean matched = switch (meta.getId()) {
            case "retrocommands" -> version.equals("0.8.4");
            case "retroapi" -> version.equals("0.5.7");
            default -> false;
        };
        if (!matched) System.err.println("[SugarPerms] Unsupported Retro integration " + version);
        return matched;
    }
    private static boolean has(ModContainer mod, String type, String method, String descriptor) {
        var path = mod.findPath(type + ".class");
        if (path.isEmpty()) return false;
        var node = new ClassNode();
        try {
            new ClassReader(Files.readAllBytes(path.get())).accept(node, ClassReader.SKIP_CODE);
        } catch (IOException | RuntimeException ex) {
            return false;
        }
        return node.methods.stream().anyMatch(found -> found.name.equals(method) && found.desc.equals(descriptor));
    }
    public void acceptTargets(Set<String> own, Set<String> others) {}
    public List<String> getMixins() { return null; }
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
