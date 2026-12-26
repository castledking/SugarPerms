package probe;

import com.mojang.authlib.GameProfile;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.server.permission.DefaultPermissionLevel;
import net.minecraftforge.server.permission.PermissionAPI;

/** A mod with permissions, for Forge 1.10.2 and 1.12.2. */
@Mod(modid = "probe", version = "1", acceptableRemoteVersions = "*")
public final class ForgeProbe {
    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        for (DefaultPermissionLevel level : DefaultPermissionLevel.values()) {
            PermissionAPI.registerNode("probe." + level.name().toLowerCase(), level, "for " + level);
        }
        Probe.listen((player, node) -> PermissionAPI.hasPermission(new GameProfile(Probe.id(player), player), node, null));
    }
}
