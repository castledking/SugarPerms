import net.minecraft.network.packet.*;
import java.io.*;
import java.net.Socket;

// Compile against the Feather-named Beta server, never shipped with the mod.
public final class Player {
    public static void main(String[] args) throws Exception {
        try (Socket connection = new Socket("127.0.0.1", Integer.parseInt(args[0]))) {
            var in = new DataInputStream(new BufferedInputStream(connection.getInputStream()));
            var out = new DataOutputStream(new BufferedOutputStream(connection.getOutputStream()));
            Packet.serialize(new HandshakePacket(args[1]), out);
            out.flush(); // UberBukkit needs each of these in one piece, as the real client sends them
            if (!(Packet.deserialize(in, false) instanceof HandshakePacket)) throw new IOException("handshake");
            LoginPacket login = new LoginPacket();
            login.gameVersion = 14;
            login.username = args[1];
            Packet.serialize(login, out);
            out.flush();
            Thread reader = new Thread(() -> {
                try {
                    while (true) {
                        in.mark(1);
                        if (in.readUnsignedByte() == 250) {
                            in.skipNBytes(2L * in.readUnsignedShort());
                            in.skipNBytes(in.readUnsignedShort());
                            continue;
                        }
                        in.reset();
                        Packet p = Packet.deserialize(in, false);
                        if (p == null) throw new EOFException();
                        if (p instanceof PlayerMovePacket__PositionAndAngles m) {
                            synchronized (out) {
                                Packet.serialize(new PlayerMovePacket__PositionAndAngles(m.x, m.y, m.minY, m.z, m.yaw, m.pitch, true), out);
                                out.flush();
                            }
                            System.out.println("SPAWN");
                        }
                        if (p instanceof ChatMessagePacket c) System.out.println("CHAT " + (Boolean.getBoolean("raw") ? c.message : c.message.replaceAll("§.", "")));
                        if (p instanceof DisconnectPacket d) throw new IOException(d.reason);
                    }
                } catch (IOException e) { System.err.println(e); }
            });
            reader.setDaemon(true);
            reader.start();
            var input = new BufferedReader(new InputStreamReader(System.in));
            for (String line; (line = input.readLine()) != null;) {
                synchronized (out) {
                    Packet.serialize(new ChatMessagePacket(line), out);
                    out.flush();
                }
            }
        }
    }
}
