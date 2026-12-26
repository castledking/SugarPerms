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

package codes.castled.sugarperms.mods;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Puts calls to {@link Hooks} into four classes of the game, and into Forge's permission API.
 *
 * <p>Works on the class itself instead of using mixins, because old Forge versions don't have those.
 * A missing method stops the server, as running without a permission check would be worse.</p>
 */
public final class Patches {
    private static final String HOOKS = "codes/castled/sugarperms/mods/Hooks";
    /** Since Minecraft 1.10 */
    private static final String FORGE_PERMISSIONS = "net/minecraftforge/server/permission/PermissionAPI";

    private final Names names;

    public Patches(Names names) {
        this.names = names;
    }

    /** @param name the internal name of a class */
    public boolean wants(String name) {
        return name.equals(Names.SERVER) || name.equals(FORGE_PERMISSIONS)
                || this.names.is("login", name) || this.names.is("players", name) || this.names.is("commands", name);
    }

    public void apply(ClassNode type) {
        if (type.name.equals(Names.SERVER)) {
            atStart(method(type, "()V", "run"), "start", true);
            atStart(method(type, "()V", this.names.all("server.tick")), "tick", false);
            atReturn(method(type, "()V", this.names.all("server.stop")), "stop", false);
        } else if (this.names.is("login", type.name)) {
            waitAtStart(method(type, "()V", this.names.all("login.accept")), "login");
        } else if (this.names.is("players", type.name)) {
            String player = "L" + this.names.all("player")[0] + ";";
            argumentAtStart(method(type, "(" + player + ")V", this.names.all("players.add")), 1, "join");
            argumentAtStart(method(type, "(" + player + ")V", this.names.all("players.remove")), 1, "quit");
            atReturn(method(type, null, this.names.all("players.respawn")), "respawn", true);
        } else if (this.names.is("commands", type.name)) {
            replaceChecks(type);
        } else if (type.name.equals(FORGE_PERMISSIONS)) {
            argumentAtStart(method(type, null, "registerNode"), 0, "discovered");
            // The handler behind this API stays, as some mods look which one it is.
            answerAtStart(method(type, "(Lcom/mojang/authlib/GameProfile;Ljava/lang/String;L" + FORGE_PERMISSIONS.replace("PermissionAPI", "context/IContext") + ";)Z", "hasPermission"));
        }
    }

    private static MethodNode method(ClassNode type, String descriptor, String... names) {
        for (String name : names) {
            for (MethodNode method : type.methods) {
                if (method.name.equals(name) && (descriptor == null || method.desc.equals(descriptor))) {
                    return method;
                }
            }
        }
        throw new IllegalStateException("SugarPerms doesn't know this version of the game: "
                + type.name + " has no " + String.join(" or ", names));
    }

    private static void atStart(MethodNode method, String hook, boolean passThis) {
        InsnList code = new InsnList();
        if (passThis) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        }
        code.add(call(hook, passThis ? "(Ljava/lang/Object;)V" : "()V"));
        method.instructions.insert(code);
    }

    private static void argumentAtStart(MethodNode method, int argument, String hook) {
        InsnList code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, argument));
        code.add(call(hook, "(Ljava/lang/Object;)V"));
        method.instructions.insert(code);
    }

    /** The hook decides if the method runs at all. */
    private static void waitAtStart(MethodNode method, String hook) {
        LabelNode proceed = new LabelNode();
        InsnList code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(call(hook, "(Ljava/lang/Object;)Z"));
        code.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(proceed);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insert(code);
    }

    /** For a static method that says if somebody has a permission. It only goes on if there is no answer yet. */
    private static void answerAtStart(MethodNode method) {
        LabelNode unset = new LabelNode();
        InsnList code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(call("check", "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Boolean;"));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new JumpInsnNode(Opcodes.IFNULL, unset));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z"));
        code.add(new InsnNode(Opcodes.IRETURN));
        code.add(unset);
        code.add(new FrameNode(Opcodes.F_SAME1, 0, null, 1, new Object[]{"java/lang/Boolean"}));
        code.add(new InsnNode(Opcodes.POP));
        method.instructions.insert(code);
    }

    private static void atReturn(MethodNode method, String hook, boolean passResult) {
        int opcode = Type.getReturnType(method.desc).getOpcode(Opcodes.IRETURN);
        for (AbstractInsnNode at : method.instructions.toArray()) {
            if (at.getOpcode() == opcode) {
                InsnList code = new InsnList();
                if (passResult) {
                    code.add(new InsnNode(Opcodes.DUP));
                }
                code.add(call(hook, passResult ? "(Ljava/lang/Object;)V" : "()V"));
                method.instructions.insertBefore(at, code);
            }
        }
    }

    /** Asks the hook wherever the game asks a command if a player may use it: to run it, to list it and in /help. */
    private void replaceChecks(ClassNode type) {
        int found = 0;
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode at : method.instructions.toArray()) {
                if (at.getOpcode() != Opcodes.INVOKEINTERFACE) {
                    continue;
                }
                MethodInsnNode check = (MethodInsnNode) at;
                if (this.names.is("command", check.owner) && this.names.is("command.canUse", check.name)) {
                    int arguments = Type.getArgumentTypes(check.desc).length;
                    method.instructions.set(at, call("canUse", arguments == 1
                            ? "(Ljava/lang/Object;Ljava/lang/Object;)Z"
                            : "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z"));
                    found++;
                }
            }
        }
        if (found < 3) {
            throw new IllegalStateException("SugarPerms doesn't know this version of the game: " + type.name
                    + " checks commands in " + found + " places instead of 3 or more");
        }
    }

    private static MethodInsnNode call(String hook, String descriptor) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, hook, descriptor);
    }
}
