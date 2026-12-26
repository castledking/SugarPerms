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

import java.util.ArrayList;
import java.util.List;

/** Text with section sign codes, for games that cut off or refuse longer lines. */
public final class ShortText {
    private static final char SIGN = '\u00a7';

    private ShortText() {}

    /** Cuts a line into parts, at spaces if possible. Each part starts in the colour the last one ended with. */
    public static List<String> split(String line, int limit) {
        List<String> parts = new ArrayList<>();
        String style = "";
        while (style.length() + line.length() > limit) {
            int room = limit - style.length();
            int space = line.lastIndexOf(' ', room);
            int end = space > room / 2 ? space : room;
            if (end != space && line.charAt(end - 1) == SIGN) {
                end--;
            }
            String part = style + line.substring(0, end);
            parts.add(part);
            style = styleAtEnd(part);
            line = line.substring(end == space ? end + 1 : end);
        }
        parts.add(style + line);
        return parts;
    }

    private static String styleAtEnd(String text) {
        String style = "";
        for (int i = 0; i + 1 < text.length(); i++) {
            if (text.charAt(i) == SIGN) {
                char code = Character.toLowerCase(text.charAt(++i));
                if ("klmno".indexOf(code) < 0) { // a colour also ends bold and the like
                    style = "";
                }
                if (code != 'r' && style.indexOf(code) < 0) {
                    style += "" + SIGN + code;
                }
            }
        }
        return style;
    }

    /** As many as fit, if they are sent as one text with a separator of one character. */
    public static List<String> fitting(List<String> words, int limit) {
        int length = -1;
        for (int i = 0; i < words.size(); i++) {
            length += words.get(i).length() + 1;
            if (length > limit) {
                return words.subList(0, i);
            }
        }
        return words;
    }
}
