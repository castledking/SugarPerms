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

package codes.castled.sugarperms.mixin;

import codes.castled.sugarperms.BetaServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(targets = "net.minecraft.server.MinecraftServer", remap = false)
abstract class ServerMixin {
    @Inject(method = "method_2166", at = @At("HEAD"))
    private void start(CallbackInfoReturnable<Boolean> ci) {
        BetaServer.start();
    }

    @Inject(method = "method_2171", at = @At("TAIL"))
    private void tick(CallbackInfo ci) {
        BetaServer.tick();
    }

    @Inject(method = "method_2170", at = @At("HEAD"))
    private void stop(CallbackInfo ci) {
        BetaServer.stop();
    }

    @Inject(method = "method_2162", at = @At("HEAD"), cancellable = true)
    private void console(String input, @Coerce Object sender, CallbackInfo ci) {
        if (sender == this && BetaServer.console(input)) ci.cancel();
    }
}
