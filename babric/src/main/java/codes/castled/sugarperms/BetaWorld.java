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

import java.lang.reflect.Field;

/** Only called from server-thread lifecycle hooks. Store the name, never a world reference. */
final class BetaWorld {
    private static final Field WORLD, DIMENSION, ID;
    static {
        try {
            WORLD = Class.forName("net.minecraft.class_69").getField("field_1596");
            DIMENSION = WORLD.getType().getField("field_216");
            ID = DIMENSION.getType().getField("field_2179");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static String current(Object player) {
        try {
            int id = ID.getInt(DIMENSION.get(WORLD.get(player)));
            return switch (id) {
                case 0 -> "world";
                case -1 -> "world_nether";
                case 1 -> "world_the_end";
                default -> "legacy:dim_" + id;
            };
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
