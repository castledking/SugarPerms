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

import java.util.HashMap;
import java.util.Map;

/** Makes modern chat text readable on a Beta client, which only knows 16 colours and a small font. */
public final class BetaText {
    private BetaText() {}

    // The client's font.txt. Anything else is invisible there.
    private static final String FONT = " !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_"
            + "abcdefghijklmnopqrstuvwxyz{|}~\u2302\u00c7\u00fc\u00e9\u00e2\u00e4\u00e0\u00e5\u00e7\u00ea\u00eb\u00e8"
            + "\u00ef\u00ee\u00ec\u00c4\u00c5\u00c9\u00e6\u00c6\u00f4\u00f6\u00f2\u00fb\u00f9\u00ff\u00d6\u00dc\u00f8"
            + "\u00a3\u00d8\u00d7\u0192\u00e1\u00ed\u00f3\u00fa\u00f1\u00d1\u00aa\u00ba\u00bf\u00ae\u00ac\u00bd\u00bc"
            + "\u00a1\u00ab\u00bb";
    private static final Map<Character, String> REPLACEMENTS = new HashMap<>();

    static {
        for (String pair : new String[]{"`'", "\u2019'", "\u2022-", "\u2013-", "\u2014-", "\u2192->", "\u2190<-", "\u2026...", "\u2714+", "\u2718x"}) {
            REPLACEMENTS.put(pair.charAt(0), pair.substring(1));
        }
    }

    /** @param text one line with section sign codes */
    public static String line(String text) {
        return line(text, true);
    }

    /** As above for Minecraft 1.1 to 1.2.5, which can show any character. */
    public static String colours(String text) {
        return line(text, false);
    }

    private static String line(String text, boolean smallFont) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7') {
                if (++i == text.length()) break;
                char code = Character.toLowerCase(text.charAt(i));
                // Beta shows an unknown code as white, so bold and the like would lose the colour.
                if (code == 'r') code = 'f';
                if ("0123456789abcdef".indexOf(code) >= 0) out.append(c).append(code);
            } else if (!smallFont || FONT.indexOf(c) >= 0) {
                out.append(c);
            } else {
                out.append(REPLACEMENTS.getOrDefault(c, ""));
            }
        }
        return out.toString();
    }
}
