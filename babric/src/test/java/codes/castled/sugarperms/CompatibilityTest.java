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

import me.lucko.fabric.api.permissions.v0.*;
import net.fabricmc.fabric.api.util.TriState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CompatibilityTest {
    @TempDir Path dir;

    @Test void defaultsAndExplicitDenials() {
        Object a = new Object(), b = new Object();
        PermissionCheckEvent provider = (player, node) -> player == a ? TriState.FALSE : TriState.DEFAULT;
        PermissionCheckEvent.EVENT.register(provider);
        try {
            assertFalse(Permissions.check(a, "test.use", true));
            assertTrue(Permissions.check(b, "test.use", true));
            assertFalse(Permissions.require("test.use").test(b));
        } finally {
            PermissionCheckEvent.EVENT.unregister(provider);
        }
        assertTrue(Permissions.check(a, "test.use", true));
    }

    @Test void optionsAndProviderRemoval() {
        OptionRequestEvent provider = (player, key) -> Optional.of("Builder");
        OptionRequestEvent.EVENT.register(provider);
        try {
            assertEquals("Builder", Options.get(this, "title", "Guest"));
        } finally {
            OptionRequestEvent.EVENT.unregister(provider);
        }
        assertEquals("Guest", Options.get(this, "title", "Guest"));
    }

    @Test void commandsOnlyRestrict() {
        for (TriState state : TriState.values()) assertFalse(CommandPolicy.allow(false, state));
        assertFalse(CommandPolicy.allow(true, TriState.FALSE));
        assertTrue(CommandPolicy.allow(true, TriState.DEFAULT));
        assertTrue(CommandPolicy.allow(true, TriState.TRUE));
    }

    @Test void disabledAndExplicitRoots() throws IOException {
        Path path = dir.resolve("commands.properties");
        assertNull(new CommandPolicy(path).permission("msg"));
        Files.writeString(path, "synthetic-command-permissions=true\ncommand.msg=chat.private\ncommand.home=auto\n");
        CommandPolicy rules = new CommandPolicy(path);
        assertEquals("chat.private", rules.permission("msg"));
        assertEquals("retrocommands.command.home", rules.permission("home"));
        assertNull(rules.permission("op"));
        Files.writeString(path, "command.home=*");
        assertThrows(IOException.class, () -> new CommandPolicy(path));
    }

    @Test void namesStayIsolated() {
        UUID auth = UUID.randomUUID();
        assertEquals(auth, LegacyIdentity.authenticated(auth));
        assertNotEquals(LegacyIdentity.beta("Birch"), LegacyIdentity.offline("Birch"));
        assertNotEquals(LegacyIdentity.beta("Birch"), LegacyIdentity.beta("birch"));
        assertEquals(UUID.fromString("455c275b-ccdd-3d5d-88d0-7487f463fa67"), LegacyIdentity.beta("Maple"));
        assertThrows(IllegalArgumentException.class, () -> LegacyIdentity.beta(" "));
    }

    @Test void suggestionReplacementIsBoundedAndExpires() {
        List<String> lines = new ArrayList<>(), labels = new ArrayList<>();
        for (int i = 0; i < 256; i++) labels.add("command" + i);
        SugarTabSession session = new SugarTabSession(0, true, () -> labels, lines::add);
        session.refresh();
        assertEquals(9, lines.size());
        assertTrue(lines.stream().allMatch(line -> line.length() <= 90));
        lines.clear();
        session.refresh();
        assertTrue(lines.isEmpty());
        labels.clear();
        session.refresh();
        assertEquals(List.of("SugarTab2: ."), lines);
        assertTrue(session.expired(60_000_000_000L));
    }

    @Test void claimNamesUseCanonicalOperations() {
        assertEquals("claimslist", Claims.ordinary(new String[]{"list"}));
        assertEquals("accesstrust", Claims.ordinary(new String[]{"trust","Birch","access"}));
        assertEquals("3dsubdivideclaims", Claims.ordinary(new String[]{"sub","1","2"}));
    }
}
