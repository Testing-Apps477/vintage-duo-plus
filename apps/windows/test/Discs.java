import desktop.Game;
import desktop.Library;
import java.io.File;
import java.util.List;
import java.util.TreeSet;

/** Checks that the library lists the PS1 and PSP discs of make_test_discs.py's folder and no other console's. args[0]: that folder. */
class Discs {
    public static void main(String[] args) {
        Library.INSTANCE.setFolders(List.of(new File(args[0])));
        TreeSet<String> right = new TreeSet<>();
        for (String name : new File(args[0]).list()) {
            if (name.startsWith("yes") && !name.endsWith(".bin") && !name.contains("Disc 2")) right.add(name);
        }
        // Twice: read from the discs, then from what the first time kept.
        for (int time = 0; time < 2; time++) {
            TreeSet<String> listed = new TreeSet<>();
            for (Game game : Library.INSTANCE.games()) {
                listed.add(game.getFile().getName());
                System.out.println(game.getPlatform() + " " + game.getFile().getName() + " " + game.getGameCode());
                if (game.getFile().getName().contains("PSP") != game.getPlatform().name().equals("PSP")) throw new AssertionError("Wrong console");
            }
            if (!listed.equals(right)) throw new AssertionError("Not right: " + listed);
        }
        System.exit(0);
    }
}
