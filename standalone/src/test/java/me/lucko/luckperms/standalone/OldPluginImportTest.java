/*
 * This file is part of LuckPerms, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.luckperms.standalone;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import me.lucko.luckperms.common.cacheddata.type.MetaCache;
import me.lucko.luckperms.common.cacheddata.type.PermissionCache;
import me.lucko.luckperms.common.cacheddata.result.TristateResult;
import me.lucko.luckperms.common.commands.misc.ImportCommand;
import me.lucko.luckperms.common.model.Group;
import me.lucko.luckperms.common.model.PermissionHolder;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.node.types.Inheritance;
import me.lucko.luckperms.common.verbose.event.CheckOrigin;
import me.lucko.luckperms.standalone.app.LuckPermsApplication;
import me.lucko.luckperms.standalone.utils.TestPluginBootstrap.TestPlugin;
import me.lucko.luckperms.standalone.utils.TestPluginProvider;
import me.lucko.luckperms.standalone.utils.TestSender;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.event.cause.DeletionCause;
import net.luckperms.api.model.data.DataType;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.util.Tristate;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests {@code /lp import Permissions} and {@code /lp import GroupManager}. */
public class OldPluginImportTest {
    private static final List<String> WORLDS = ImmutableList.of("world", "world_nether", "creative", "museum");

    /**
     * Compares the answers of LuckPerms after an import with those of the original plugins.
     *
     * <p>They are from bukkit-beta/lab/old_answers.py. The environment variable OLD_ANSWERS can name another file it has made.</p>
     */
    @Test
    public void testLikeTheOriginals(@TempDir Path tempDir) throws IOException {
        String other = System.getenv("OLD_ANSWERS");
        List<JsonElement> cases;
        try (InputStream in = other != null ? Files.newInputStream(Path.of(other)) : getClass().getResourceAsStream("/old-plugins.json.gz")) {
            cases = new Gson().fromJson(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8), JsonArray.class).asList();
        }

        List<String> wrong = new ArrayList<>();
        int[] compared = {0};
        TestPluginProvider.use(tempDir, (app, bootstrap, plugin) -> {
            addWorlds(plugin);
            for (int i = 0; i < cases.size(); i++) {
                JsonObject data = cases.get(i).getAsJsonObject();
                String name = data.get("plugin").getAsString();
                clear(plugin, tempDir.resolve(name), strings(data, "users"));
                for (Map.Entry<String, JsonElement> file : data.getAsJsonObject("files").entrySet()) {
                    write(tempDir.resolve(name).resolve(file.getKey()), file.getValue().getAsString());
                }
                String messages = String.join("\n", importFiles(app, plugin, name)) + "\n";
                compared[0] += compare(plugin, data, messages, "case " + i + " " + name + " ", wrong);
            }
        });
        System.out.println(cases.size() + " cases, " + compared[0] + " answers compared, " + wrong.size() + " wrong");
        assertTrue(wrong.isEmpty(), () -> wrong.size() + " wrong answers:\n" + String.join("\n", wrong));
        assertTrue(compared[0] > 1000);
    }

    private static final String GROUPS = "groups:\n  Default: {default: true, permissions: [base.a], info: {build: true}}\n";

    @Test
    public void testNamesAndEntriesThatLuckPermsCantHave(@TempDir Path tempDir) {
        write(tempDir.resolve("Permissions/world.yml"), "groups:\n" +
                "  Default: {default: false, permissions: [lost.a]}\n" +
                "  0123: {default: true, inheritance: [gone], permissions: [plain.a, 'group.admins', 'prefix.5.x', '-foo.*', 'a.b.*'], info: {prefix: '<red>[N] '}}\n" +
                "  The Best: {inheritance: ['0123'], permissions: [" + "x".repeat(300) + "]}\n" +
                "users:\n" +
                "  yes: {group: the best}\n" +
                "  017: {group: Default}\n" +
                "  has space: {group: The Best}\n" +
                "  same: {group: '0123'}\n");
        TestPluginProvider.use(tempDir, (app, bootstrap, plugin) -> {
            for (String name : ImmutableList.of("yes", "017", "same")) {
                plugin.getStorage().savePlayerData(id(name), name).join();
            }
            List<String> messages = importFiles(app, plugin, "Permissions");
            for (String expected : ImmutableList.of(
                    "Found 4 groups of Permissions 2, and 3 players with more than the default group. Importing the groups and 2 players.",
                    "Groups that are not in the files: gone of 0123",
                    "Left out, because these permissions mean something else to LuckPerms: group.admins of 0123, prefix.5.x of 0123",
                    "Left out, because Permissions 2 ignored denials with a *: -foo.* of 0123",
                    "Left out, because it is too long: xxxx",
                    "doesn't know theirs yet. Import again when they have joined: has space",
                    "Groups with a new name: Default is old-default, The Best is the_best",
                    "others need a protection plugin: Default, 0123, The Best")) {
                assertMessage(expected, messages);
            }

            QueryOptions world = world("world");
            assertEquals(ImmutableSet.of("default", "old-default", "0123", "the_best"), plugin.getGroupManager().getAll().keySet());
            assertEquals("The Best", mainGroup(plugin, user(plugin, "yes"), world));
            assertEquals("Default", mainGroup(plugin, user(plugin, "017"), world));
            assertEquals("0123", mainGroup(plugin, user(plugin, "same"), world));
            assertTrue(check(user(plugin, "yes"), world, "plain.a").result().asBoolean());
            assertTrue(check(user(plugin, "yes"), world, "a.b").result().asBoolean());
            assertEquals(Tristate.UNDEFINED, check(user(plugin, "yes"), world, "foo.a").result());
            assertTrue(check(user(plugin, "017"), world, "lost.a").result().asBoolean());
            assertFalse(check(user(plugin, "017"), world, "plain.a").result().asBoolean());
            assertEquals("&4[N] ", info(user(plugin, "same"), world, "prefix"));
            assertFalse(breaks(user(plugin, "same"), world));
        });
    }

    @Test
    public void testFilesOfOtherVersions(@TempDir Path tempDir) {
        TestPluginProvider.use(tempDir, (app, bootstrap, plugin) -> {
            assertMessage("There is no folder", importFiles(app, plugin, "permissions"));

            write(tempDir.resolve("Permissions/world/groups.yml"), "groups: {}");
            assertMessage("is from Permissions 3, which had other rules", importFiles(app, plugin, "Permissions"));

            write(tempDir.resolve("GroupManager/globalgroups.yml"), "groups: {}");
            assertMessage("is from a newer GroupManager, which has other rules", importFiles(app, plugin, "GroupManager"));

            delete(tempDir.resolve("GroupManager"));
            write(tempDir.resolve("GroupManager/worlds/world/groups.yml"), GROUPS + "  g:shared: {}\n");
            write(tempDir.resolve("GroupManager/worlds/world/users.yml"), "users: {}");
            assertMessage("is from a newer GroupManager, which has other rules", importFiles(app, plugin, "GroupManager"));

            write(tempDir.resolve("GroupManager/worlds/world/groups.yml"), "groups: {Default: {default: true}");
            assertMessage("groups.yml", importFiles(app, plugin, "GroupManager"));

            delete(tempDir.resolve("Permissions"));
            write(tempDir.resolve("Permissions/world.yml"), "groups: {A B: {}, a_b: {}}");
            assertMessage("there already is one with that name", importFiles(app, plugin, "Permissions"));
            assertEquals(ImmutableSet.of("default"), plugin.getGroupManager().getAll().keySet());
        });
    }

    @Test
    public void testAccountsNeedConsent(@TempDir Path tempDir) {
        UUID account = UUID.fromString("c1d60c50-70b5-4722-8057-87767557e50d");
        write(tempDir.resolve("Permissions/world.yml"), GROUPS + "  Admins: {permissions: ['*'], info: {build: true}}\nusers:\n  Luck: {group: Admins}\n  Unknown: {group: Admins}\n");
        TestPluginProvider.use(tempDir, (app, bootstrap, plugin) -> {
            plugin.getStorage().savePlayerData(account, "Luck").join();
            List<String> messages = importFiles(app, plugin, "Permissions");
            assertMessage("can't prove who owns the account today. Add --accounts to import these players too: Luck", messages);
            assertMessage("this server verifies accounts and doesn't know theirs yet. Import again when they have joined: Unknown", messages);
            assertMessage("Importing the groups and 0 players", messages);
            assertFalse(check(plugin.getStorage().loadUser(account, "Luck").join(), world("world"), "any").result().asBoolean());

            assertMessage("Importing the groups and 1 players", importFiles(app, plugin, "Permissions --accounts"));
            User user = plugin.getStorage().loadUser(account, "Luck").join();
            assertTrue(check(user, world("world"), "any").result().asBoolean());
            assertEquals("Admins", mainGroup(plugin, user, world("world")));
            assertEquals(ImmutableList.of(Inheritance.builder("admins").build()), user.normalData().asList()); // and not in the default group too
        });
    }

    @Test
    public void testExistingData(@TempDir Path tempDir) {
        write(tempDir.resolve("Permissions/world.yml"), GROUPS + "  Staff: {permissions: [new.a], info: {build: true}}\nusers:\n  Maple: {group: Staff}\n");
        TestPluginProvider.use(tempDir, (app, bootstrap, plugin) -> {
            plugin.getStorage().savePlayerData(id("Maple"), "Maple").join();
            app.getCommandExecutor().execute("creategroup staff").join();
            app.getCommandExecutor().execute("group staff permission set old.a true").join();
            app.getCommandExecutor().execute("creategroup other").join();
            app.getCommandExecutor().execute("user Maple parent add other").join();

            importFiles(app, plugin, "Permissions");
            User maple = user(plugin, "Maple");
            for (String permission : ImmutableList.of("new.a", "old.a", "base.a")) {
                assertTrue(check(maple, world("world"), permission).result().asBoolean(), permission);
            }
            assertTrue(maple.normalData().asSet().contains(Inheritance.builder("other").build()));

            importFiles(app, plugin, "Permissions --replace");
            maple = user(plugin, "Maple");
            assertTrue(check(maple, world("world"), "new.a").result().asBoolean());
            assertFalse(check(maple, world("world"), "old.a").result().asBoolean());
            assertEquals(ImmutableList.of(Inheritance.builder("staff").build()), maple.normalData().asList());
        });
        // it is saved
        TestPluginProvider.use(tempDir, (app, bootstrap, plugin) -> {
            assertTrue(check(user(plugin, "Maple"), world("world"), "new.a").result().asBoolean());
            assertEquals("Staff", mainGroup(plugin, user(plugin, "Maple"), world("world")));
        });
    }

    private static void assertMessage(String expected, List<String> messages) {
        assertTrue(messages.stream().anyMatch(x -> x.contains(expected)), () -> expected + " is not in\n" + String.join("\n", messages));
    }

    private static int compare(TestPlugin plugin, JsonObject data, String messages, String label, List<String> wrong) {
        int compared = 0;
        for (Map.Entry<String, JsonElement> entry : data.getAsJsonObject("answers").entrySet()) {
            String[] question = entry.getKey().split(" ", 3);
            QueryOptions world = world(question[1]);
            String name = question[2];
            PermissionHolder holder = question[0].equals("groupInfo") ? group(plugin, name, world) : user(plugin, name);

            List<String> expected = new ArrayList<>();
            List<String> about;
            if (question[0].equals("has")) {
                about = strings(data, "permissions");
                entry.getValue().getAsString().chars().forEach(x -> expected.add(x == '1' ? "true" : x == '0' ? "false" : "!"));
            } else {
                about = question[0].endsWith("nfo") ? strings(data, "info") : ImmutableList.of("");
                entry.getValue().getAsJsonArray().forEach(x -> expected.add(x.getAsString().equals("null") ? "" : x.getAsString()));
            }

            if (question[0].equals("group") && messages.contains("no order of the groups fits") && messages.split("no order of the groups fits all of them: ")[1].split("\n")[0].contains(name.toLowerCase())) {
                continue; // the import said so
            }
            for (int i = 0; i < expected.size(); i++) {
                if (expected.get(i).startsWith("!")) {
                    continue; // the original failed
                }
                String answer = answer(plugin, holder, world, question[0], about.get(i));
                compared++;
                if (!expected.get(i).equals(answer)) {
                    wrong.add(label + entry.getKey() + " " + about.get(i) + ": " + answer + " instead of " + expected.get(i));
                }
            }
        }
        return compared;
    }

    private static String answer(TestPlugin plugin, PermissionHolder holder, QueryOptions world, String question, String about) {
        switch (question) {
            case "has":
                return String.valueOf(check(holder, world, about).result().asBoolean());
            case "breaks":
                return String.valueOf(breaks(holder, world));
            case "group":
                return mainGroup(plugin, (User) holder, world);
            default:
                return info(holder, world, about);
        }
    }

    private static TristateResult check(PermissionHolder holder, QueryOptions world, String permission) {
        PermissionCache permissions = holder.getCachedData().getPermissionData(world);
        return permissions.checkPermission(permission, CheckOrigin.INTERNAL);
    }

    /** Only if it is set, a denied wildcard is not about it. */
    private static boolean breaks(PermissionHolder holder, QueryOptions world) {
        TristateResult result = check(holder, world, "permissions.build");
        return result.result() != Tristate.FALSE || !result.node().getKey().equals("permissions.build");
    }

    private static String info(PermissionHolder holder, QueryOptions world, String key) {
        MetaCache meta = holder.getCachedData().getMetaData(world);
        String value = key.equals("prefix") ? meta.getPrefix(CheckOrigin.INTERNAL).result() : key.equals("suffix") ? meta.getSuffix(CheckOrigin.INTERNAL).result()
                : meta.getMetaValue(key, CheckOrigin.INTERNAL).result();
        return value == null ? "" : value;
    }

    /** The name an old plugin would get, like Vault does it. */
    private static String mainGroup(TestPlugin plugin, User user, QueryOptions world) {
        String name = user.getPrimaryGroup().calculateValue(world);
        return plugin.getGroupManager().getIfLoaded(name).calculateDisplayName(world).orElse(name);
    }

    /** "default" is always the group of everyone, so one with this name that wasn't has another name now. */
    private static Group group(TestPlugin plugin, String oldName, QueryOptions world) {
        String name = oldName.toLowerCase().replace(' ', '_');
        Group group = plugin.getGroupManager().getIfLoaded(name);
        return name.equals("default") && !group.calculateDisplayName(world).orElse(name).equals(oldName) ? plugin.getGroupManager().getIfLoaded("old-default") : group;
    }

    private static QueryOptions world(String name) {
        return QueryOptions.contextual(ImmutableContextSet.of(DefaultContextKeys.WORLD_KEY, name));
    }

    private static UUID id(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static User user(TestPlugin plugin, String name) {
        User user = plugin.getUserManager().getIfLoaded(id(name));
        return user != null ? user : plugin.getStorage().loadUser(id(name), name).join();
    }

    private static void addWorlds(TestPlugin plugin) {
        plugin.getContextManager().registerCalculator(new ContextCalculator<Object>() {
            @Override
            public void calculate(Object target, ContextConsumer consumer) {

            }

            @Override
            public ContextSet estimatePotentialContexts() {
                ImmutableContextSet.Builder worlds = ImmutableContextSet.builder();
                WORLDS.forEach(world -> worlds.add(DefaultContextKeys.WORLD_KEY, world));
                return worlds.build();
            }
        });
    }

    /** @return the messages about it */
    private static List<String> importFiles(LuckPermsApplication app, TestPlugin plugin, String arguments) {
        List<String> messages = new CopyOnWriteArrayList<>();
        TestSender sender = new TestSender();
        sender.setConsole(true);
        sender.addMessageSink(x -> messages.add(PlainTextComponentSerializer.plainText().serialize(x)));
        app.getCommandExecutor().execute(sender, "import " + arguments).join();
        ImportCommand command = (ImportCommand) plugin.getCommandManager().getMainCommands().get("import");
        await().atMost(10, TimeUnit.SECONDS).pollInterval(2, TimeUnit.MILLISECONDS).until(() -> !command.isRunning());
        return messages;
    }

    /** Removes everything that an import before has made. */
    private static void clear(TestPlugin plugin, Path files, List<String> users) {
        for (Group group : ImmutableList.copyOf(plugin.getGroupManager().getAll().values())) {
            if (group.getName().equals("default")) {
                group.clearNodes(DataType.NORMAL, null, false);
                plugin.getStorage().saveGroup(group).join();
            } else {
                plugin.getStorage().deleteGroup(group, DeletionCause.INTERNAL).join();
            }
        }
        for (String name : users) {
            plugin.getStorage().savePlayerData(id(name), name).join();
            User user = user(plugin, name);
            user.clearNodes(DataType.NORMAL, null, true);
            plugin.getStorage().saveUser(user).join();
            plugin.getUserManager().unload(user.getUniqueId());
        }
        delete(files);
    }

    private static void delete(Path files) {
        if (!Files.exists(files)) {
            return;
        }
        try (Stream<Path> old = Files.walk(files)) {
            old.sorted(Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> strings(JsonObject object, String key) {
        List<String> strings = new ArrayList<>();
        object.getAsJsonArray(key).forEach(x -> strings.add(x.getAsString()));
        return strings;
    }
}
