import net.milkbowl.vault.chat.Chat;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** A plugin that uses Vault. Only for paper.py, never shipped. */
public final class VaultProbe extends JavaPlugin {
    @Override
    @SuppressWarnings("deprecation")
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Permission permission = getServer().getServicesManager().getRegistration(Permission.class).getProvider();
        Chat chat = getServer().getServicesManager().getRegistration(Chat.class).getProvider();
        Player player = (Player) sender;
        String nether = "world_nether";
        Object answer;
        switch (args[0]) {
            case "name": answer = permission.getName() + "," + chat.getName() + "," + permission.isEnabled() + "," + permission.hasGroupSupport(); break;
            case "has": answer = permission.has(player, args[1]) + "," + permission.playerHas(player, args[1])
                    + "," + permission.playerHas(player.getWorld().getName(), Bukkit.getOfflinePlayer(player.getName()), args[1]); break;
            case "nether": answer = permission.playerHas(nether, player, args[1]); break;
            case "add": answer = permission.playerAdd(null, player, args[1]); break;
            case "remove": answer = permission.playerRemove(null, player, args[1]); break;
            case "join": answer = permission.playerAddGroup(null, player, args[1]); break;
            case "groups": answer = permission.getPrimaryGroup(player) + "," + permission.playerInGroup(player, args[1]) + "," + permission.getPlayerGroups(player).length; break;
            case "group": answer = permission.groupHas((String) null, args[1], args[2]); break;
            case "prefix": answer = chat.getPlayerPrefix(player) + chat.getGroupPrefix((String) null, args[1]) + chat.getPlayerSuffix(player); break;
            case "setprefix": chat.setPlayerPrefix(player, args[1]); answer = "done"; break;
            case "info": answer = chat.getPlayerInfoInteger(player, args[1], -1) + "," + chat.getGroupInfoInteger((String) null, args[2], args[1], -1); break;
            default: return false;
        }
        sender.sendMessage("VAULT " + String.join(" ", args) + "=" + answer + ";");
        return true;
    }
}
