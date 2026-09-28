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

package me.lucko.luckperms.standalone;

import com.google.common.collect.ImmutableMap;
import me.lucko.luckperms.standalone.app.integration.CommandExecutor;
import me.lucko.luckperms.standalone.utils.CommandTester;
import me.lucko.luckperms.standalone.utils.TestPluginProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

public class DemoteDuplicateTest {

    private static final Map<String, String> CONFIG = ImmutableMap.<String, String>builder()
            .put("log-notify", "false")
            .put("commands-rate-limit", "false")
            .build();

    @Test
    public void testDemoteWithDuplicateNodeSameGroup(@TempDir Path tempDir) {
        TestPluginProvider.use(tempDir, CONFIG, (app, bootstrap, plugin) -> {
            CommandExecutor executor = app.getCommandExecutor();

            plugin.getStorage().savePlayerData(UUID.fromString("c1d60c50-70b5-4722-8057-87767557e50d"), "Luck").join();

            new CommandTester(executor)
                    .whenRunCommand("createtrack staff")
                    .whenRunCommand("creategroup mod")
                    .whenRunCommand("creategroup admin")

                    .whenRunCommand("track staff append mod")
                    .whenRunCommand("track staff append admin")

                    .clearMessageBuffer()

                    // permanent admin
                    .givenHasPermissions("luckperms.user.parent.add")
                    .whenRunCommand("user Luck parent add admin")

                    // temporary admin (same group, different expiry -> distinct node)
                    .givenHasPermissions("luckperms.user.parent.addtemp")
                    .whenRunCommand("user Luck parent addtemp admin 1d")

                    .clearMessageBuffer()

                    // demote with both a permanent and a temporary node for admin
                    .givenHasPermissions("luckperms.user.demote")
                    .whenRunCommand("user Luck demote staff")
                    .thenExpect("""
                            [LP] Demoting luck along track staff from admin to mod in context global.
                            [LP] mod <--- admin
                            """
                    )

                    // the kept node was the permanent one, so mod must not carry an expiry
                    .givenHasPermissions("luckperms.user.parent.info")
                    .whenRunCommand("user Luck parent info")
                    .thenExpect("""
                            [LP] luck's Parents:  (page 1 of 1 - 2 entries)
                            > default
                            > mod
                            """
                    )

                    .clearMessageBuffer()

                    // promote back up with a duplicate node for mod
                    .givenHasPermissions("luckperms.user.parent.addtemp")
                    .whenRunCommand("user Luck parent addtemp mod 1d")

                    .clearMessageBuffer()

                    .givenHasPermissions("luckperms.user.promote")
                    .whenRunCommand("user Luck promote staff")
                    .thenExpect("""
                            [LP] Promoting luck along track staff from mod to admin in context global.
                            [LP] mod ---> admin
                            """
                    );
        });
    }

    @Test
    public void testPromoteRemovesPreviousGroup(@TempDir Path tempDir) {
        TestPluginProvider.use(tempDir, CONFIG, (app, bootstrap, plugin) -> {
            CommandExecutor executor = app.getCommandExecutor();

            plugin.getStorage().savePlayerData(UUID.fromString("c1d60c50-70b5-4722-8057-87767557e50d"), "Luck").join();

            new CommandTester(executor)
                    .whenRunCommand("createtrack staff")
                    .whenRunCommand("creategroup mod")
                    .whenRunCommand("creategroup srmod")
                    .whenRunCommand("creategroup admin")

                    .whenRunCommand("track staff append mod")
                    .whenRunCommand("track staff append srmod")
                    .whenRunCommand("track staff append admin")

                    .clearMessageBuffer()

                    // start on admin
                    .givenHasPermissions("luckperms.user.parent.add")
                    .whenRunCommand("user Luck parent add admin")

                    .clearMessageBuffer()

                    // demote admin -> srmod, admin must be removed
                    .givenHasPermissions("luckperms.user.demote")
                    .whenRunCommand("user Luck demote staff")
                    .thenExpect("""
                            [LP] Demoting luck along track staff from admin to srmod in context global.
                            [LP] mod <--- srmod <--- admin
                            """
                    )

                    .givenHasPermissions("luckperms.user.parent.info")
                    .whenRunCommand("user Luck parent info")
                    .thenExpect("""
                            [LP] luck's Parents:  (page 1 of 1 - 2 entries)
                            > default
                            > srmod
                            """
                    )

                    .clearMessageBuffer()

                    // a temporary node for srmod is added alongside the permanent one
                    .givenHasPermissions("luckperms.user.parent.addtemp")
                    .whenRunCommand("user Luck parent addtemp srmod 1d")

                    .clearMessageBuffer()

                    // promote srmod -> admin, srmod (both perm + temp) must be removed
                    .givenHasPermissions("luckperms.user.promote")
                    .whenRunCommand("user Luck promote staff")
                    .thenExpect("""
                            [LP] Promoting luck along track staff from srmod to admin in context global.
                            [LP] mod ---> srmod ---> admin
                            """
                    )

                    .givenHasPermissions("luckperms.user.parent.info")
                    .whenRunCommand("user Luck parent info")
                    .thenExpect("""
                            [LP] luck's Parents:  (page 1 of 1 - 2 entries)
                            > admin
                            > default
                            """
                    );
        });
    }
}
