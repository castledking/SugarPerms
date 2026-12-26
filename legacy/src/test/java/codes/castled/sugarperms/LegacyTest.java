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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static codes.castled.sugarperms.LegacyIdentity.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

class LegacyTest {
    @TempDir Path dir;

    @Test void onlyVerifiedLoginsUseTheAccountId() {
        UUID account = UUID.randomUUID(), offline = LegacyIdentity.offline("Maple"), name = LegacyIdentity.beta("Maple");
        assertEquals(account, LegacyIdentity.choose(AUTO, "Maple", account, true));
        assertEquals(name, LegacyIdentity.choose(AUTO, "Maple", account, false));
        assertEquals(name, LegacyIdentity.choose(AUTO, "Maple", offline, true));
        assertEquals(name, LegacyIdentity.choose(AUTO, "Maple", null, true));
        assertEquals(account, LegacyIdentity.choose(SERVER, "Maple", account, false));
        assertEquals(name, LegacyIdentity.choose(SERVER, "Maple", null, false));
        assertEquals(name, LegacyIdentity.choose(NAME, "Maple", account, true));
        assertEquals(AUTO, LegacyIdentity.Mode.parse(" Auto "));
        assertThrows(IllegalArgumentException.class, () -> LegacyIdentity.Mode.parse("maybe"));
    }

    @Test void namesStayIsolated() {
        UUID auth = UUID.randomUUID();
        assertEquals(auth, LegacyIdentity.authenticated(auth));
        assertNotEquals(LegacyIdentity.beta("Birch"), LegacyIdentity.offline("Birch"));
        assertNotEquals(LegacyIdentity.beta("Birch"), LegacyIdentity.beta("birch"));
        assertEquals(UUID.fromString("455c275b-ccdd-3d5d-88d0-7487f463fa67"), LegacyIdentity.beta("Maple"));
        assertThrows(IllegalArgumentException.class, () -> LegacyIdentity.beta(" "));
    }

    @Test void policyIsOptInAndValidated() throws IOException {
        Path path = dir.resolve("commands.properties");
        assertNull(new CommandPolicy(path, "synthetic-command-permissions=false\ncommand.msg=auto\n", false).permission("msg", "x.msg"));
        Files.writeString(path, "synthetic-command-permissions=true\ncommand.msg=chat.private \ncommand.home=auto\n");
        CommandPolicy rules = new CommandPolicy(path, "", false);
        assertEquals("chat.private", rules.permission("msg", "x.msg"));
        assertEquals("x.home", rules.permission("home", "x.home"));
        assertNull(rules.permission("op", "x.op"));
        assertEquals(Set.of("home", "msg"), rules.declared());
        Files.writeString(path, "command.home=*");
        assertThrows(IOException.class, () -> new CommandPolicy(path, "", true));
        Files.writeString(path, "synthetic-command-permissions=true\ncommand.*=auto\ncommand.msg=chat.private\n");
        assertThrows(IOException.class, () -> new CommandPolicy(path, "", false));
        rules = new CommandPolicy(path, "", true);
        assertEquals("x.op", rules.permission("op", "x.op"));
        assertEquals("chat.private", rules.permission("msg", "x.msg"));
        assertEquals(Set.of("msg"), rules.declared());
    }

    @Test void chatKeepsColoursTheClientKnows() {
        assertEquals("\u00a7bLP \u00a7f\u00bb ok", BetaText.line("\u00a7bL\u00a7lP \u00a7r\u00bb ok"));
        assertEquals("a -> b - 'c'...", BetaText.line("a \u2192 b \u2022 `c`\u2026"));
        assertEquals("", BetaText.line("\u23f5\u00a7"));
        assertEquals("\u00a7b\u0416 \u00a7f\u2022", BetaText.colours("\u00a7b\u00a7l\u0416 \u00a7r\u2022"));
    }

    @Test
    void longLinesAreCutAtSpacesAndKeepTheirColour() {
        String line = "\u00a7c\u00a7lred words " + String.join("", java.util.Collections.nCopies(40, "of text ")) + "\u00a7aend";
        java.util.List<String> parts = ShortText.split(line, 119);
        assertEquals(3, parts.size());
        for (String part : parts) {
            assertTrue(part.length() <= 119, part);
            assertTrue(part.startsWith("\u00a7c\u00a7l"), part);
        }
        assertEquals(line.replaceAll("\u00a7.", ""), String.join(" ", parts).replaceAll("\u00a7.", ""));
        assertEquals(java.util.Collections.singletonList("short"), ShortText.split("short", 119));
    }

    @Test
    void aColourCodeIsNeverCutInHalf() {
        for (int before = 1; before < 30; before++) {
            String line = String.join("", java.util.Collections.nCopies(before, "x")) + "\u00a7a" + String.join("", java.util.Collections.nCopies(60, "y"));
            StringBuilder all = new StringBuilder();
            for (String part : ShortText.split(line, 20)) {
                assertTrue(part.length() <= 20 && !part.endsWith("\u00a7"), part);
                all.append(part.replaceAll("\u00a7.", ""));
            }
            assertEquals(line.replaceAll("\u00a7.", ""), all.toString());
        }
    }

    @Test
    void onlyAsManyWordsAsFit() {
        java.util.List<String> words = java.util.Arrays.asList("aaaa", "bbbb", "cccc");
        assertEquals(words, ShortText.fitting(words, 14));
        assertEquals(words.subList(0, 2), ShortText.fitting(words, 13));
        assertTrue(ShortText.fitting(java.util.Collections.<String>emptyList(), 5).isEmpty());
    }
}
