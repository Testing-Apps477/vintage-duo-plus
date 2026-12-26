import java.io.File;
import java.util.Arrays;

/** Loads each of the program's libraries by itself, so a missing part of one shows. args[0]: their folder. */
class Load {
    public static void main(String[] args) throws Exception {
        if (args.length == 2) { System.load(args[1]); return; }
        boolean ok = true;
        File[] files = new File(args[0]).getAbsoluteFile().listFiles((d, n) -> n.endsWith(".dll"));
        Arrays.sort(files);
        for (File f : files) {
            Process p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "test/Load.java", "-", f.getPath()).inheritIO().start();
            int code = p.waitFor();
            System.out.println(f.getName() + (code == 0 ? " loads" : " FAILED (" + code + ")"));
            ok &= code == 0;
        }
        System.exit(ok && files.length >= 14 ? 0 : 1);
    }
}
