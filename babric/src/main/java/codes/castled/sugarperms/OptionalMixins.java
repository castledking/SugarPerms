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
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;
import java.util.*;

public final class OptionalMixins implements IMixinConfigPlugin {
    public void onLoad(String pkg) {}
    public String getRefMapperConfig() { return null; }
    public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin.endsWith(".ClaimsMixin")) {
            return FabricLoader.getInstance().getModContainer("griefprevention3d")
                    .filter(mod -> mod.getMetadata().getVersion().getFriendlyString().equals("19.3.9"))
                    .filter(mod -> mod.findPath("com/griefprevention/historical/HistoricalServer.class").isPresent())
                    .isPresent();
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
    public void acceptTargets(Set<String> own, Set<String> others) {}
    public List<String> getMixins() { return null; }
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
