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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Players for run.py, for Minecraft Beta 1.7.3 to 1.6.4. Does the same as bots.js.
 * java -cp server.jar OldBots.java server.jar port protocol [forge]
 *
 * Packets of these versions don't say how long they are. Mojang's server has the code to read all of
 * them, so this lets it do that, and only looks into the few that matter here.
 */
public class OldBots {
    private static final Map<String, OldBots> PLAYERS = new ConcurrentHashMap<>();
    private static final Object READING = new Object(); // the game keeps buffers in static fields
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final AtomicInteger CONNECTIONS = new AtomicInteger();
    private static Method read;
    private static int port, protocol;
    private static boolean forge;
    private static boolean early; // up to 1.2.5

    private final String name;
    private final Socket socket;
    private final Wire in;
    private DataOutputStream out;
    private double[] at;
    private int falling; // so many more steps
    private volatile boolean placed;
    private boolean ended;

    public static void main(String[] args) throws Exception {
        port = Integer.parseInt(args[1]);
        protocol = Integer.parseInt(args[2]);
        forge = args.length > 3;
        early = protocol < 39;
        read = findReader(new File(args[0]));
        byte[] buffer = new byte[8192];
        StringBuilder text = new StringBuilder();
        for (int count; (count = System.in.read(buffer)) > 0; ) {
            text.append(new String(buffer, 0, count, StandardCharsets.UTF_8));
            for (int end; (end = text.indexOf("\n")) >= 0; text.delete(0, end + 1)) {
                String line = text.substring(0, end);
                try {
                    run(value(line, "do"), value(line, "name"), value(line, "text"));
                } catch (Exception e) {
                    say(value(line, "name"), "error", e.toString());
                }
            }
        }
        System.exit(0);
    }

    private static void run(String action, String name, String text) throws Exception {
        if (action.equals("join")) {
            Thread thread = new Thread(() -> {
                try {
                    new OldBots(name).play();
                } catch (Exception e) {
                    say(name, "end", e.toString());
                }
            }, name);
            thread.start();
            return;
        }
        OldBots player = PLAYERS.get(name);
        if (action.equals("quit")) {
            player.end("bye");
        } else if (action.equals("portal")) {
            player.placePortal();
        } else {
            player.send(action.equals("chat") ? 0x03 : 0xCB, data -> string(data, text));
        }
    }

    private OldBots(String name) throws Exception {
        this.name = name;
        // Beta 1.8 to 1.1 make each address wait for five seconds between two connections, so everyone has their own
        int number = CONNECTIONS.incrementAndGet();
        this.socket = new Socket(InetAddress.getByName("127.0.0.1"), port,
                InetAddress.getByAddress(new byte[]{127, (byte) (ProcessHandle.current().pid() % 250 + 1), (byte) (number / 250), (byte) (number % 250 + 1)}), 0);
        this.socket.setTcpNoDelay(true);
        this.in = new Wire(this.socket.getInputStream());
        this.out = new DataOutputStream(this.socket.getOutputStream());
        PLAYERS.put(name, this);
    }

    private void play() throws Exception {
        send(0x02, data -> {
            if (early) {
                string(data, protocol < 28 ? this.name : this.name + ";127.0.0.1:" + port);
                return;
            }
            data.writeByte(protocol);
            string(data, this.name);
            string(data, "127.0.0.1");
            data.writeInt(port);
        });
        Thread walk = new Thread(() -> {
            // The server only looks for portals when a player moves, and 1.3 wants that in every tick.
            while (!this.ended) {
                try {
                    Thread.sleep(20);
                    synchronized (this) {
                        if (this.falling > 0) {
                            this.falling--;
                            this.at[1] -= 0.1;
                        }
                    }
                    stand();
                } catch (Exception e) {
                    return;
                }
            }
        });
        walk.setDaemon(true);
        walk.start();
        try {
            while (true) {
                byte[] packet = next();
                receive(packet[0] & 255, new DataInputStream(new ByteArrayInputStream(packet, 1, packet.length - 1)));
            }
        } catch (InvocationTargetException e) {
            end(e.getCause().toString());
        } catch (Exception e) {
            end(e.toString());
        }
    }

    private byte[] next() throws Exception {
        this.in.waitForMore();
        synchronized (READING) {
            Object[] values = new Object[read.getParameterCount()];
            for (int i = 0; i < values.length; i++) {
                Class<?> type = read.getParameterTypes()[i];
                values[i] = DataInput.class.isAssignableFrom(type) ? new DataInputStream(this.in)
                        : type == boolean.class ? (Object) false : type == Socket.class ? this.socket : null;
            }
            if (forge && this.in.first == 0x01) {
                // Forge has a longer number for the world, which Mojang's code can't read
                DataInputStream login = new DataInputStream(this.in);
                login.readFully(new byte[5]);
                string(login);
                login.readFully(new byte[8]);
            } else if (read.invoke(null, values) == null) {
                throw new IOException("end of stream");
            }
            byte[] packet = this.in.seen.toByteArray();
            this.in.seen.reset();
            return packet;
        }
    }

    private void receive(int id, DataInputStream data) throws Exception {
        switch (id) {
            case 0x00:
                if (protocol > 14) {
                    int number = data.readInt();
                    send(0x00, reply -> reply.writeInt(number));
                }
                break;
            case 0x02:
                send(0x01, login -> {
                    login.writeInt(protocol);
                    string(login, this.name);
                    world(login, true);
                });
                break;
            case 0xFD:
                string(data);
                encrypt(bytes(data), bytes(data));
                break;
            case 0xFC:
                this.in.cipher = this.incoming;
                if (forge) {
                    // Forge kicks everyone who doesn't log in like this before the real login
                    send(0x01, login -> {
                        login.writeInt(1405675035); // murmur3 of "FML"
                        string(login, "default");
                        login.write(new byte[]{-1, 2, 0, 0, 0}); // 2 is the version of its protocol
                    });
                }
                send(0xCD, reply -> reply.writeByte(0));
                break;
            case 0x01:
                data.readInt();
                string(data);
                if (early) {
                    data.skipBytes(protocol < 28 ? 8 : 0);
                    if (protocol >= 23) {
                        string(data);
                    }
                    int first = protocol > 14 ? data.readInt() : 0;
                    say("login", "" + (protocol < 28 ? data.readByte() : data.readInt()));
                    say("mode", "" + first);
                    break;
                }
                int mode = data.readByte();
                say("login", "" + (forge ? data.readInt() : data.readByte()));
                say("mode", "" + (mode & 7));
                break;
            case 0x09:
                say("world", "" + (protocol < 28 ? data.readByte() : data.readInt()));
                break;
            case 0x46:
                if (data.readByte() == 3) {
                    say("mode", "" + data.readByte());
                }
                break;
            case 0x08:
                if ((protocol >= 73 ? data.readFloat() : data.readShort()) <= 0) {
                    say("died", "");
                    if (early) {
                        send(0x09, reply -> world(reply, false));
                    } else {
                        send(0xCD, reply -> reply.writeByte(1));
                    }
                }
                break;
            case 0x35:
                if (this.placed) {
                    int blockX = data.readInt(), blockY = data.readUnsignedByte(), blockZ = data.readInt();
                    if (data.readUnsignedByte() == 90) { // it replaces tall grass, which players can float on here
                        this.at = new double[]{blockX + 0.5, blockY, blockZ + 0.5};
                        this.placed = false;
                    }
                }
                break;
            case 0x67:
                if (early && data.readByte() == 0) {
                    say("slot", data.readShort() + " " + data.readShort());
                }
                break;
            case 0x0D:
                double x = data.readDouble();
                data.readDouble(); // where the eyes are
                double y = data.readDouble(), z = data.readDouble();
                synchronized (this) {
                    // Early versions let players appear in the air. They can't pick up anything there.
                    // When they fall into the ground, they are sent back to where they were before.
                    this.falling = early && this.falling == 0 ? 27 : 0;
                    this.at = new double[]{x, y, z};
                    if (early) {
                        stand(); // exactly there once, or the server ignores everything from now on
                    }
                }
                say("position", (int) Math.floor(x) + " " + (int) Math.floor(y + 0.01) + " " + (int) Math.floor(z));
                break;
            case 0x03:
                say("chat", string(data));
                break;
            case 0xCB:
                say("tab", string(data).replace('\0', ' '));
                break;
            case 0xFA:
                if (string(data).equals("FML") && bytes(data)[0] == 0) { // which mods does the client have?
                    send(0xFA, reply -> {
                        string(reply, "FML");
                        reply.writeShort(9);
                        reply.write(new byte[]{1, 0, 0, 0, 0, 0, 0, 0, 0}); // none, and none are missing
                    });
                }
                break;
            case 0xFF:
                end(string(data));
                break;
            default:
        }
    }

    /** What a client of these versions says about the world when it logs in or respawns. The server doesn't look at it. */
    private static void world(DataOutputStream data, boolean login) throws IOException {
        byte[] rest = new byte[login ? 3 : 4]; // difficulty, height and players, or difficulty, mode and height
        if (login) {
            data.write(new byte[protocol < 28 ? 8 : 0]); // seed
            if (protocol >= 23) {
                string(data, "default");
            }
            data.write(new byte[protocol > 14 ? 4 : 0]); // mode
        }
        data.write(new byte[protocol < 28 ? 1 : 4]); // dimension
        if (protocol > 14) {
            data.write(rest);
        }
        if (!login && protocol > 14) {
            data.write(new byte[protocol < 28 ? 8 : 0]);
            if (protocol >= 23) {
                string(data, "default");
            }
        }
    }

    private Cipher incoming;

    private void encrypt(byte[] key, byte[] token) throws Exception {
        byte[] secret = new byte[16];
        RANDOM.nextBytes(secret);
        Cipher rsa = Cipher.getInstance("RSA");
        rsa.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key)));
        byte[] hiddenSecret = rsa.doFinal(secret), hiddenToken = rsa.doFinal(token);
        send(0xFC, data -> {
            data.writeShort(hiddenSecret.length);
            data.write(hiddenSecret);
            data.writeShort(hiddenToken.length);
            data.write(hiddenToken);
        });
        Cipher outgoing = Cipher.getInstance("AES/CFB8/NoPadding");
        outgoing.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new IvParameterSpec(secret));
        this.incoming = Cipher.getInstance("AES/CFB8/NoPadding");
        this.incoming.init(Cipher.DECRYPT_MODE, new SecretKeySpec(secret, "AES"), new IvParameterSpec(secret));
        this.outgoing = outgoing;
    }

    private Cipher outgoing;

    private void stand() throws IOException {
        double[] at = this.at;
        if (at != null) {
            send(early ? 0x0D : 0x0B, data -> {
                data.writeDouble(at[0]);
                data.writeDouble(at[1]);
                data.writeDouble(at[1] + 1.62);
                data.writeDouble(at[2]);
                if (early) { // looks down, so that /give drops things there
                    data.writeFloat(0);
                    data.writeFloat(90);
                }
                data.writeBoolean(true);
            });
        }
    }

    /** In creative mode, any block can be put into the hand. Early versions have to /give it. */
    private void placePortal() throws Exception {
        int x = (int) Math.floor(this.at[0]), y = (int) Math.floor(this.at[1] + 0.01), z = (int) Math.floor(this.at[2]);
        this.placed = early;
        stand(); // after a teleport, the server ignores everything else until then
        send(0x10, data -> data.writeShort(0));
        if (!early) {
            send(0x6B, data -> {
                data.writeShort(36);
                portal(data);
            });
        }
        send(0x0F, data -> {
            data.writeInt(x);
            data.writeByte(y - 1);
            data.writeInt(z);
            data.writeByte(1);
            portal(data);
            data.write(new byte[early ? 0 : 3]);
        });
    }

    private static void portal(DataOutputStream data) throws IOException {
        data.writeShort(90);
        data.writeByte(1);
        data.writeShort(0);
        if (!early) {
            data.writeShort(-1);
        }
    }

    private interface Body {
        void write(DataOutputStream data) throws IOException;
    }

    private synchronized void send(int id, Body body) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(packet);
        data.writeByte(id);
        body.write(data);
        byte[] bytes = packet.toByteArray();
        this.out.write(this.outgoing == null ? bytes : this.outgoing.update(bytes));
        this.out.flush();
    }

    private void end(String reason) {
        synchronized (this) {
            if (this.ended) {
                return;
            }
            this.ended = true;
        }
        PLAYERS.remove(this.name, this);
        try {
            this.socket.close();
        } catch (IOException e) {
            // it's over anyway
        }
        say("end", reason);
    }

    /** Decrypts, and keeps what the game has read. */
    private static final class Wire extends InputStream {
        private final InputStream in;
        private final ByteArrayOutputStream seen = new ByteArrayOutputStream();
        private volatile Cipher cipher;
        private int first = -1;

        private Wire(InputStream in) {
            this.in = in;
        }

        private void waitForMore() throws IOException {
            this.first = this.in.read();
            if (this.first < 0) {
                throw new IOException("end of stream");
            }
            if (this.cipher != null) {
                this.first = this.cipher.update(new byte[]{(byte) this.first})[0] & 255;
            }
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count;
            if (this.first >= 0) {
                buffer[offset] = (byte) this.first;
                this.first = -1;
                count = 1;
            } else {
                count = this.in.read(buffer, offset, length);
                if (count > 0 && this.cipher != null) {
                    System.arraycopy(this.cipher.update(buffer, offset, count), 0, buffer, offset, count);
                }
            }
            if (count > 0) {
                this.seen.write(buffer, offset, count);
            }
            return count;
        }
    }

    /** The static method of a class that reads any packet and returns that same class. */
    private static Method findReader(File jar) throws IOException {
        Method reader = null;
        try (JarFile file = new JarFile(jar)) {
            for (String entry : file.stream().map(e -> e.getName()).filter(e -> e.endsWith(".class") && !e.contains("/") || e.startsWith("net/minecraft")).toArray(String[]::new)) {
                if (!entry.endsWith(".class")) {
                    continue;
                }
                try {
                    byte[] content = file.getInputStream(file.getJarEntry(entry)).readAllBytes();
                    // the blocks have to be there before the items, or 1.0 to 1.2.5 can't read a packet with an item
                    boolean blocks = early && new String(content, StandardCharsets.ISO_8859_1).contains("\7bedrock");
                    Class<?> type = Class.forName(entry.substring(0, entry.length() - 6).replace('/', '.'), blocks, OldBots.class.getClassLoader().getParent());
                    if (reader != null) {
                        continue;
                    }
                    for (Method method : type.getDeclaredMethods()) {
                        boolean input = false, flag = false;
                        for (Class<?> parameter : method.getParameterTypes()) {
                            input |= parameter == DataInput.class || parameter == DataInputStream.class;
                            flag |= parameter == boolean.class;
                        }
                        if (input && flag && method.getReturnType() == type && Modifier.isStatic(method.getModifiers())) {
                            method.setAccessible(true);
                            reader = method;
                        }
                    }
                } catch (ClassNotFoundException | LinkageError e) {
                    // not this one
                }
            }
        }
        if (reader == null) {
            throw new IOException("This server has no packets");
        }
        return reader;
    }

    private static void string(DataOutputStream data, String text) throws IOException {
        data.writeShort(text.length());
        data.writeChars(text);
    }

    private static String string(DataInputStream data) throws IOException {
        char[] text = new char[data.readShort()];
        for (int i = 0; i < text.length; i++) {
            text[i] = data.readChar();
        }
        return new String(text);
    }

    private static byte[] bytes(DataInputStream data) throws IOException {
        byte[] bytes = new byte[data.readShort()];
        data.readFully(bytes);
        return bytes;
    }

    private static String value(String json, String key) {
        Matcher found = Pattern.compile("\"" + key + "\": ?\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        return found.find() ? found.group(1).replaceAll("\\\\(.)", "$1") : null;
    }

    private void say(String type, String text) {
        say(this.name, type, text);
    }

    private static final PrintStream OUT = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);

    private static synchronized void say(String name, String type, String text) {
        StringBuilder safe = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                safe.append('\\').append(c);
            } else if (c < ' ') {
                safe.append(String.format("\\u%04x", (int) c));
            } else {
                safe.append(c);
            }
        }
        OUT.println("{\"name\":\"" + name + "\",\"type\":\"" + type + "\",\"text\":\"" + safe + "\"}");
    }
}
