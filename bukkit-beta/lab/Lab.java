import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerPreLoginEvent;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;

/** An ordinary plugin which asks the server about permissions. Only for the lab, never shipped. */
public final class Lab extends JavaPlugin implements Listener {
    private PermissionAttachment attachment;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_LOGIN, this, (listener, event) -> {
            Player player = ((PlayerLoginEvent) event).getPlayer();
            System.out.println("LAB login " + describe(player, "lab.guarded"));
        }, Event.Priority.Normal, this);
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_PRELOGIN, this, (listener, event) -> {
            PlayerPreLoginEvent login = (PlayerPreLoginEvent) event;
            System.out.println("LAB prelogin " + login.getName());
            if (login.getName().equals("Thorn")) {
                login.disallow(PlayerPreLoginEvent.Result.KICK_OTHER, "LAB no thorns");
            }
        }, Event.Priority.High, this);
    }

    @Override
    public void onDisable() {
    }

    private static String describe(Player player, String node) {
        return player.getName() + " " + node + "=" + player.hasPermission(node) + "/" + player.isPermissionSet(node);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player player = (Player) sender;
        switch (command.getName()) {
            case "check":
                sender.sendMessage("LAB " + describe(player, args[0]) + " op=" + player.isOp());
                return true;
            case "travel":
                for (World world : Bukkit.getServer().getWorlds()) {
                    if (world != player.getWorld()) {
                        player.teleport(world.getSpawnLocation());
                        break;
                    }
                }
                sender.sendMessage("LAB now in " + player.getWorld().getName());
                return true;
            case "attach":
                if (this.attachment != null) {
                    this.attachment.remove();
                    this.attachment = null;
                } else {
                    this.attachment = player.addAttachment(this, args[0], true);
                }
                return true;
            case "shout":
                // Poseidon 1 and UberBukkit ignore the permission in Server.broadcast, so ask for the players
                for (Permissible listener : getServer().getPluginManager().getPermissionSubscriptions(args[0])) {
                    if (listener instanceof Player && listener.hasPermission(args[0])) {
                        ((Player) listener).sendMessage("LAB heard " + args[1]);
                    }
                }
                return true;
            default:
                sender.sendMessage("LAB ran " + command.getName());
                return true;
        }
    }
}
