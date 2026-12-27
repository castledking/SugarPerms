import com.nijiko.permissions.PermissionHandler;
import com.nijikokun.bukkit.Permissions.Permissions;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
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

    /** {@code /old has <node>} and {@code /old builds} for the player, or {@code /old <method> <texts>} with - for null and + for a space. */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String answer = "no such method";
        if (args[0].equals("has") && args.length == 2) {
            answer = String.valueOf(this.handler.has((Player) sender, args[1]));
        } else if (args[0].equals("builds")) {
            // what the server asks when a player places a block, and when one is gone
            Block block = ((Player) sender).getLocation().getBlock();
            BlockPlaceEvent place = new BlockPlaceEvent(block, block.getState(), block, null, (Player) sender, true);
            getServer().getPluginManager().callEvent(place);
            BlockBreakEvent gone = new BlockBreakEvent(block, (Player) sender);
            getServer().getPluginManager().callEvent(gone);
            answer = (place.canBuild() && !place.isCancelled()) + "/" + !gone.isCancelled();
        } else {
            Object[] texts = Arrays.stream(args).skip(1).map(x -> x.equals("-") ? null : x.replace('+', ' ')).toArray();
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
        String question = String.join(" ", args);
        if (question.length() + answer.length() > 45) {
            question = args[0]; // or it takes two lines
        }
        sender.sendMessage("OLD " + question + " = " + answer.replace('§', '$') + ";");
        return true;
    }
}
