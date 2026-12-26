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
 * Puts calls to {@link Hooks} into a few classes of the game, and into Forge's permission API.
 *
 * <p>Works on the class itself instead of using mixins, because old Forge versions don't have those.
 * A missing method stops the server, as running without a permission check would be worse.</p>
 */
public final class Patches {
    private static final String HOOKS = "codes/castled/sugarperms/mods/Hooks";
    /** Since Minecraft 1.10 */
    private static final String FORGE_PERMISSIONS = "net/minecraftforge/server/permission/PermissionAPI";

    /** GriefPrevention3D for Beta 1.7.3 and 1.7.10 */
    static final String CLAIMS = "com/griefprevention/historical/HistoricalServer";

    private final Names names;

    public Patches(Names names) {
        this.names = names;
    }

    public static boolean areClaimsHere(ClassLoader loader) {
        return loader.getResource(CLAIMS + ".class") != null;
    }

    /** @param name the internal name of a class */
    public boolean wants(String name) {
        return name.equals(Names.SERVER) || name.equals(FORGE_PERMISSIONS) || name.equals(CLAIMS)
                || this.names.is("login", name) || this.names.is("players", name) || this.names.is("commands", name)
                || this.names.isEarly() && (this.names.is("handler", name) || this.names.is("play", name)
                || name.equals(RetroCommands.NODE) || name.equals(RetroCommands.DISPATCHER) || name.equals(RetroCommands.REGISTRY));
    }

    public void apply(ClassNode type) {
        if (type.name.equals(Names.SERVER)) {
            atStart(method(type, "()V", "run"), "start", true);
            atStart(method(type, "()V", this.names.all("server.tick")), "tick", false);
            atReturn(method(type, "()V", this.names.all("server.stop")), "stop", false);
        } else if (this.names.is("login", type.name)) {
            askAtStart(method(type, this.names.isEarly() ? null : "()V", this.names.all("login.accept")), "login");
        } else if (this.names.isEarly() && this.names.is("play", type.name)) {
            MethodNode command = method(type, "(Ljava/lang/String;)V", this.names.all("play.command"));
            EarlyCommand.read(command, true);
            askAtStart(command, "typed");
        } else if (this.names.isEarly() && this.names.is("handler", type.name)) {
            MethodNode run = method(type, null, this.names.all("handler.run"));
            EarlyCommand.read(run, false);
            askAtStart(run, "queued");
        } else if (type.name.equals(RetroCommands.NODE)) {
            changeAnswer(method(type, "(Ljava/lang/Object;)Z", "canUse"), "canUse");
        } else if (type.name.equals(RetroCommands.DISPATCHER)) {
            onlySuggestUsable(type);
        } else if (type.name.equals(RetroCommands.REGISTRY)) {
            type.methods.stream().filter(method -> method.name.equals("manual") && method.desc.endsWith("Ljava/lang/String;)Z"))
                    .forEach(method -> askAtStart(method, "hidden"));
        } else if (this.names.is("players", type.name)) {
            String player = "L" + this.names.all("player")[0] + ";";
            argumentAtStart(method(type, "(" + player + ")V", this.names.all("players.add")), 1, "join");
            argumentAtStart(method(type, "(" + player + ")V", this.names.all("players.remove")), 1, "quit");
            atReturn(method(type, null, this.names.all("players.respawn")), "respawn", true);
        } else if (this.names.is("commands", type.name)) {
            replaceChecks(type);
        } else if (type.name.equals(CLAIMS)) {
            askForClaims(type);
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

    /** The hook gets this and the argument, if there is one, or the first two of a static method. It decides if the method runs at all. */
    private static void askAtStart(MethodNode method, String hook) {
        LabelNode proceed = new LabelNode();
        InsnList code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        if (Type.getArgumentTypes(method.desc).length == 0) {
            code.add(new InsnNode(Opcodes.ACONST_NULL));
        } else {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        }
        code.add(call(hook, "(Ljava/lang/Object;Ljava/lang/Object;)Z"));
        code.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
        if (Type.getReturnType(method.desc) == Type.BOOLEAN_TYPE) {
            code.add(new InsnNode(Opcodes.ICONST_0));
            code.add(new InsnNode(Opcodes.IRETURN));
        } else {
            code.add(new InsnNode(Opcodes.RETURN));
        }
        code.add(proceed);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insert(code);
    }

    /** The hook gets the result, this and the argument, and gives the result back. */
    private static void changeAnswer(MethodNode method, String hook) {
        for (AbstractInsnNode at : method.instructions.toArray()) {
            if (at.getOpcode() == Opcodes.IRETURN) {
                InsnList code = new InsnList();
                code.add(new VarInsnNode(Opcodes.ALOAD, 0));
                code.add(new VarInsnNode(Opcodes.ALOAD, 1));
                code.add(call(hook, "(ZLjava/lang/Object;Ljava/lang/Object;)Z"));
                method.instructions.insertBefore(at, code);
            }
        }
    }

    /** Brigadier only looks if somebody can use a command before it runs one, but not before it suggests one. */
    private static void onlySuggestUsable(ClassNode type) {
        String node = "L" + RetroCommands.NODE + ";";
        String usable = "sugarperms$listUsable";
        MethodInsnNode original = null;
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode at : method.instructions.toArray()) {
                if (at.getOpcode() == Opcodes.INVOKEVIRTUAL && ((MethodInsnNode) at).name.equals("listSuggestions")) {
                    original = (MethodInsnNode) at;
                    method.instructions.set(at, new MethodInsnNode(Opcodes.INVOKESTATIC, type.name, usable, original.desc.replace("(", "(" + node)));
                }
            }
        }
        if (original == null) {
            throw new IllegalStateException("SugarPerms doesn't know this version of Brigadier");
        }
        MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, usable, original.desc.replace("(", "(" + node), null, null);
        LabelNode proceed = new LabelNode();
        InsnList code = method.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, Type.getArgumentTypes(original.desc)[0].getInternalName(), "getSource", "()Ljava/lang/Object;"));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, RetroCommands.NODE, "canUse", "(Ljava/lang/Object;)Z"));
        code.add(new JumpInsnNode(Opcodes.IFNE, proceed));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "com/mojang/brigadier/suggestion/Suggestions", "empty", "()Ljava/util/concurrent/CompletableFuture;"));
        code.add(new InsnNode(Opcodes.ARETURN));
        code.add(proceed);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new VarInsnNode(Opcodes.ALOAD, 2));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, RetroCommands.NODE, original.name, original.desc));
        code.add(new InsnNode(Opcodes.ARETURN));
        method.maxStack = 3;
        method.maxLocals = 3;
        type.methods.add(method);
    }

    /** Every command goes through one static method, with the player first and the words of the command last. */
    private static void askForClaims(ClassNode type) {
        for (MethodNode method : type.methods) {
            if (method.name.equals("execute") && method.desc.endsWith(";III[Ljava/lang/String;)V") && (method.access & Opcodes.ACC_STATIC) != 0) {
                LabelNode proceed = new LabelNode();
                InsnList code = new InsnList();
                code.add(new VarInsnNode(Opcodes.ALOAD, 0));
                code.add(new VarInsnNode(Opcodes.ALOAD, 4));
                code.add(call("claim", "(Ljava/lang/Object;[Ljava/lang/String;)Z"));
                code.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
                code.add(new InsnNode(Opcodes.RETURN));
                code.add(proceed);
                code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                method.instructions.insert(code);
                return;
            }
        }
        Log.warn("This version of GriefPrevention3D is unsupported. griefprevention.* permissions have no effect on its commands.", null);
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
