package probe;

import net.legacyfabric.fabric.api.command.v2.CommandRegistrar;
import net.legacyfabric.fabric.api.command.v2.lib.sponge.CommandCallable;
import net.legacyfabric.fabric.api.command.v2.lib.sponge.CommandResult;
import net.legacyfabric.fabric.api.permission.v1.PermissibleCommandSource;
import net.legacyfabric.fabric.api.permission.v1.PermissionsApiHolder;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Optional;

/** A command with a permission, made with Legacy Fabric API. */
final class LegacyFabricProbe {
    private LegacyFabricProbe() {}

    /** Who answers the permission API */
    static String api() {
        return PermissionsApiHolder.getPlayerPermissionsApi().getId();
    }

    static void register() {
        // A proxy, because the names of the game's types in this interface depend on the loader. The API can build
        // commands too, but in most versions only on clients.
        CommandCallable command = (CommandCallable) Proxy.newProxyInstance(LegacyFabricProbe.class.getClassLoader(), new Class<?>[]{CommandCallable.class}, (self, method, args) -> {
            switch (method.getName()) {
                case "testPermission":
                    return ((PermissibleCommandSource) args[0]).hasPermission("probe.use");
                case "process":
                    Probe.answer("someone", "probe.more", ((PermissibleCommandSource) args[0]).hasPermission("probe.more"));
                    return CommandResult.success();
                case "getSuggestions":
                    return Collections.emptyList();
                case "hashCode":
                    return 1;
                case "equals":
                    return self == args[0];
                default:
                    return method.getReturnType() == Optional.class ? Optional.empty() : null;
            }
        });
        CommandRegistrar.EVENT.register((commands, dedicated) -> commands.register(command, "probe"));
    }
}
