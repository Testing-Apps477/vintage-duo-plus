import java.io.File;

/** Starts an update to a version with its download, or with "msi" says where it put the package inside an installer. */
public class Update {
    public static void main(String[] args) {
        File file = new File(args[1]);
        if (args[0].equals("msi")) System.out.println(desktop.Updates.INSTANCE.msi(file));
        else desktop.Updates.INSTANCE.install(new desktop.Updates.Release(args[0], "", 0, null), file);
        System.exit(0);
    }
}
