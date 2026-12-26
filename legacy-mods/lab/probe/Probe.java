package probe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.BiFunction;

/** Asks a permission API what mods.py writes to question.txt, as "player question", and prints the answer. */
final class Probe {
    private Probe() {}

    static void listen(BiFunction<String, String, Object> api) {
        Path question = Paths.get("question.txt");
        Thread thread = new Thread(() -> {
            try {
                while (true) {
                    Thread.sleep(20);
                    if (Files.exists(question)) {
                        Path taken = Files.move(question, Paths.get("taken.txt"), StandardCopyOption.REPLACE_EXISTING);
                        String[] words = new String(Files.readAllBytes(taken), "UTF-8").split(" ");
                        answer(words[0], words[1], api.apply(words[0], words[1]));
                    }
                }
            } catch (IOException | InterruptedException e) {
                e.printStackTrace();
            }
        }, "probe");
        thread.setDaemon(true);
        thread.start();
    }

    static void answer(String player, String question, Object answer) {
        System.out.println("PROBE " + player + " " + question + " = " + answer + ".");
    }

    static UUID id(String player) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + player).getBytes());
    }
}
