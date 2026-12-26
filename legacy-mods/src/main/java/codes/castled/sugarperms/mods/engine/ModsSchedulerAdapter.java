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

package codes.castled.sugarperms.mods.engine;

import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.scheduler.JavaSchedulerAdapter;
import me.lucko.luckperms.common.sender.Sender;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class ModsSchedulerAdapter extends JavaSchedulerAdapter {
    private final LuckPermsBootstrap bootstrap;
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();

    public ModsSchedulerAdapter(LuckPermsBootstrap bootstrap) {
        super(bootstrap);
        this.bootstrap = bootstrap;
    }

    /** Runs a task on the server thread in the next tick. */
    public void executeSync(Runnable task) {
        this.tasks.add(task);
    }

    @Override
    public void executeSync(Sender ctx, Runnable task) {
        executeSync(task);
    }

    void tick() {
        // tasks added by these tasks wait for the next tick
        for (int i = this.tasks.size(); i > 0; i--) {
            try {
                this.tasks.remove().run();
            } catch (RuntimeException e) {
                this.bootstrap.getPluginLogger().severe("Exception thrown by a task on the server thread", e);
            }
        }
    }
}
