package probe;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestion;
import com.periut.retroapi.commands.RetroCommandManager;
import com.periut.retroapi.commands.RetroCommandSource;
import com.periut.retroapi.commands.api.CommandRegistrationCallback;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.api.ModInitializer;

import java.util.stream.Collectors;

import static com.periut.retroapi.commands.RetroCommandManager.argument;
import static com.periut.retroapi.commands.RetroCommandManager.literal;

/** A mod with commands for RetroCommands 0.8 and newer. Its answers are lines like those of {@link Probe}. */
public final class RetroProbe implements ModInitializer {
    private static boolean open;

    @Override
    public void onInitialize() {
        if (RetroCommandManager.getInstance() != null) {
            register(RetroCommandManager.getInstance().getDispatcher());
        } else {
            CommandRegistrationCallback.register((dispatcher, environment) -> register(dispatcher));
        }
    }

    private static void register(CommandDispatcher<RetroCommandSource> dispatcher) {
        // what the server would suggest to this player
        dispatcher.register(literal("suggest").then(argument("line", StringArgumentType.greedyString()).executes(context -> {
            String line = StringArgumentType.getString(context, "line").replace('_', ' ');
            return answer(context, line, dispatcher.getCompletionSuggestions(dispatcher.parse(line, context.getSource())).join().getList().stream()
                    .map(Suggestion::getText).collect(Collectors.joining(" ")));
        })));
        // not only for operators, but also not always there
        dispatcher.register(literal("vault").requires(source -> open && source.hasPermissionLevel(2))
                .executes(context -> answer(context, "vault", "in"))
                .then(literal("empty").requires(source -> source.hasPermissionLevel(4)).executes(context -> answer(context, "vault", "emptied"))));
        dispatcher.register(literal("open").executes(context -> {
            open = !open;
            return answer(context, "open", open);
        }));
        dispatcher.register(literal("ask").then(argument("permission", StringArgumentType.greedyString()).executes(context -> {
            String permission = StringArgumentType.getString(context, "permission");
            return answer(context, permission, Permissions.getPermissionValue(context.getSource(), permission) + " " + Permissions.check(context.getSource(), permission, true));
        })));
    }

    private static int answer(CommandContext<RetroCommandSource> context, String question, Object answer) {
        System.out.println("PROBE " + context.getSource().getName() + " " + question + " = " + answer + ".");
        return 1;
    }
}
