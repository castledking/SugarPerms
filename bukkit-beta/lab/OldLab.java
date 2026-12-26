import com.nijiko.permissions.PermissionHandler;
import com.nijikokun.bukkit.Permissions.Permissions;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.Arrays;

/** Asks the old "Permissions" plugin, as plugins did before Bukkit had permissions. Only for the lab, never shipped. */
public final class OldLab extends JavaPlugin {
    private PermissionHandler handler;

    /** Looks for it once and without a dependency, like most of them. */
    @Override
    public void onEnable() {
        Plugin found = getServer().getPluginManager().getPlugin("Permissions");
        this.handler = ((Permissions) found).getHandler();
        System.out.println("OLD found " + found.getDescription().getVersion() + " enabled=" + found.isEnabled()
                + " static=" + (Permissions.Security == this.handler));
    }

    @Override
    public void onDisable() {
    }

    /** {@code /old has <node>} for the player, or {@code /old <method> <texts>} with - for null. */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String answer = "no such method";
        if (args[0].equals("has") && args.length == 2) {
            answer = String.valueOf(this.handler.has((Player) sender, args[1]));
        } else {
            Object[] texts = Arrays.stream(args).skip(1).map(x -> x.equals("-") ? null : x).toArray();
            for (Method method : PermissionHandler.class.getMethods()) {
                if (method.getName().equals(args[0]) && method.getParameterCount() == texts.length
                        && Arrays.stream(method.getParameterTypes()).allMatch(x -> x == String.class)) {
                    try {
                        Object result = method.invoke(this.handler, texts);
                        answer = result instanceof String[] ? String.join(",", (String[]) result) : String.valueOf(result);
                    } catch (ReflectiveOperationException e) {
                        answer = String.valueOf(e.getCause());
                    }
                }
            }
        }
        // apart from the question, so that the answer can't look like a color code of the lab
        sender.sendMessage("OLD " + String.join(" ", args) + " = " + answer.replace('§', '$') + ";");
        return true;
    }
}
