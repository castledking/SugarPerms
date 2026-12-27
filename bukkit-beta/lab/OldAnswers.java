import com.nijiko.configuration.NotNullConfiguration;
import com.nijiko.permissions.Control;
import com.nijikokun.bukkit.Permissions.Listener;
import com.nijikokun.bukkit.Permissions.Permissions;
import org.anjocaido.groupmanager.GMConfiguration;
import org.anjocaido.groupmanager.GroupManager;
import org.anjocaido.groupmanager.dataholder.worlds.WorldsHolder;
import org.anjocaido.groupmanager.permissions.AnjoPermissionsHandler;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.LogManager;

/**
 * Asks the original classes of Permissions 2.7.4 and GroupManager, see old_answers.py. They don't need a server for it.
 *
 * <p>Arguments: folders, each with the files of one plugin and questions.txt. Writes answers.txt next to it.</p>
 */
public final class OldAnswers {
    interface Old {
        Object ask(String question, String world, String name, String what) throws Exception;
    }

    public static void main(String[] folders) throws Exception {
        for (String folder : folders) {
            LogManager.getLogManager().reset(); // GroupManager prints every comparison otherwise
            File files = new File(folder);
            Old old;
            try {
                old = new File(files, "Permissions").exists() ? permissions(new File(files, "Permissions")) : groupManager(new File(files, "GroupManager"));
            } catch (Exception e) {
                System.err.println(folder + " didn't load: " + e + " " + e.getStackTrace()[0] + " " + e.getStackTrace()[1]);
                old = null;
            }
            List<String> answers = new ArrayList<>();
            for (String line : Files.readAllLines(new File(files, "questions.txt").toPath(), StandardCharsets.UTF_8)) {
                String[] q = line.split("\t", -1);
                String answer;
                try {
                    answer = old == null ? "!start" : String.valueOf(old.ask(q[0], q[1], q[2], q[3]));
                } catch (Exception e) {
                    answer = "!" + e.getClass().getSimpleName();
                }
                answers.add(answer);
            }
            Files.write(new File(files, "answers.txt").toPath(), answers, StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, String method, Object result, String other, Object otherResult) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, called, args) -> called.getName().equals(method) ? result : called.getName().equals(other) ? otherResult : null);
    }

    private static Old permissions(File folder) {
        Permissions.instance = fake(Plugin.class, "getDataFolder", folder, "", null);
        Control control = new Control(new NotNullConfiguration(new File(folder, "world.yml")));
        control.setDefaultWorld("world");
        control.load();
        Permissions.Security = control;
        return (question, world, name, what) -> {
            switch (question) {
                case "has": return control.has(world, name, what);
                case "group": return control.getGroup(world, name);
                case "info": return control.getPermissionString(world, name, what);
                case "groupInfo": return what.equals("build") ? control.canGroupBuild(world, name) : control.getGroupPermissionString(world, name, what);
                case "breaks":
                    BlockBreakEvent event = new BlockBreakEvent(null, fake(Player.class, "getName", name, "getWorld", fake(World.class, "getName", world, "", null)));
                    new Listener(null).onBlockBreak(event);
                    return !event.isCancelled();
                default: throw new IllegalArgumentException(question);
            }
        };
    }

    private static Old groupManager(File folder) throws Exception {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        GroupManager plugin = (GroupManager) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(GroupManager.class);
        set(JavaPlugin.class, plugin, "dataFolder", folder);
        set(GroupManager.class, plugin, "config", new GMConfiguration(plugin));
        PrintStream err = System.err;
        System.setErr(new PrintStream(new java.io.ByteArrayOutputStream()));
        WorldsHolder worlds;
        try {
            worlds = new WorldsHolder(plugin); // takes the main world from server.properties
        } finally {
            System.setErr(err);
        }
        return (question, world, name, what) -> {
            AnjoPermissionsHandler handler = worlds.getWorldPermissions(world);
            switch (question) {
                case "has": return handler.checkUserPermission(worlds.getWorldData(world).getUser(name), what);
                case "group": return handler.getGroup(name);
                case "info": return handler.getPermissionString(name, what);
                case "groupInfo": return handler.getGroupPermissionString(name, what);
                case "breaks": return true; // it left that to others
                default: throw new IllegalArgumentException(question);
            }
        };
    }

    private static void set(Class<?> owner, Object object, String name, Object value) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }
}
