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

package codes.castled.sugarperms.mods.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Patched by {@link codes.castled.sugarperms.mods.fabric.MixinPlugin}. One line each: server, login, players, commands, and the last two for Minecraft up to 1.2.5. */
@Mixin(targets = {
        "net.minecraft.server.MinecraftServer",
        "net.minecraft.unmapped.C_58873528", "net.minecraft.unmapped.C_8983523", "net.minecraft.class_2112", "net.minecraft.class_801", "net.minecraft.class_3248",
        "net.minecraft.unmapped.C_29639016", "net.minecraft.unmapped.C_9992501", "net.minecraft.class_743", "net.minecraft.class_3324",
        "net.minecraft.unmapped.C_54345382", "net.minecraft.unmapped.C_6466407", "net.minecraft.class_981", "net.minecraft.class_0_1608",
        "net.minecraft.unmapped.C_79915627", "net.minecraft.unmapped.C_0908689",
        "net.minecraft.unmapped.C_99660737", "net.minecraft.unmapped.C_1567607"
}, remap = false)
abstract class OpenedClasses {
}
