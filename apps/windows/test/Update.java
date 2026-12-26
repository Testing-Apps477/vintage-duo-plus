import java.io.File;

/** Starts an update with a file that is already downloaded: the version, and the file. */
public class Update {
    public static void main(String[] args) {
        desktop.Updates.INSTANCE.install(new desktop.Updates.Release(args[0], "", 0, null), new File(args[1]));
        System.exit(0);
    }
}
