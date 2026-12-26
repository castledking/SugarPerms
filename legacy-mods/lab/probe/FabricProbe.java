package probe;

import com.mojang.authlib.GameProfile;
import me.lucko.fabric.api.permissions.v0.Options;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.api.ModInitializer;

/** A mod with permissions, for Legacy Fabric, Ornithe and Quilt. */
public final class FabricProbe implements ModInitializer {
    @Override
    public void onInitialize() {
        Probe.listen((player, question) -> {
            if (question.equals("api")) {
                return LegacyFabricProbe.api();
            }
            GameProfile profile = profile(player);
            return question.startsWith("option:") ? Options.get(profile, question.substring(7)).orElse("nothing")
                    : Permissions.getPermissionValue(profile, question) + " " + Permissions.check(profile, question, false) + " " + Permissions.check(profile, question, true);
        });
        if (FabricProbe.class.getResource("/net/legacyfabric/fabric/api/command/v2/CommandRegistrar.class") != null) {
            LegacyFabricProbe.register();
        }
    }

    private static GameProfile profile(String player) {
        try {
            return new GameProfile(Probe.id(player), player);
        } catch (NoSuchMethodError e) { // Minecraft 1.7.2
            try {
                return GameProfile.class.getConstructor(String.class, String.class).newInstance(Probe.id(player).toString(), player);
            } catch (ReflectiveOperationException e2) {
                throw new AssertionError(e2);
            }
        }
    }
}
