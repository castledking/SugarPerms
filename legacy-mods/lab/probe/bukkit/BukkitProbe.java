import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;

/** An ordinary plugin that asks the server about permissions. Only for paper.py, never shipped. */
public final class BukkitProbe extends JavaPlugin {
    private PermissionAttachment attachment;

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "check":
                sender.sendMessage("PROBE " + args[0] + "=" + sender.hasPermission(args[0]) + "/" + sender.isPermissionSet(args[0]) + " op=" + sender.isOp());
                return true;
            case "attach":
                if (this.attachment == null) {
                    this.attachment = sender.addAttachment(this, args[0], Boolean.parseBoolean(args[1]));
                } else {
                    this.attachment.remove();
                    this.attachment = null;
                }
                sender.sendMessage("PROBE attached " + (this.attachment != null));
                return true;
            case "shout":
                getServer().broadcast("PROBE shouts " + args[1], args[0]);
                return true;
            default:
                sender.sendMessage("PROBE ran " + command.getName());
                return true;
        }
    }
}
