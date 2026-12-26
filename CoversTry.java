import java.io.File; import java.util.*; import com.khumam.gbaduo.library.*; import desktop.*;
/** The app's own cover search, without any SteamGridDB key. */
public class CoversTry { public static void main(String[] a) throws Exception {
  Object[][] g={{"Legend of Zelda, The (USA) (Rev 1).nes","The Legend of Zelda",Platform.NES},{"Super Metroid (Japan, USA) (En,Ja).sfc","Super Metroid",Platform.SNES},{"0479 - New Super Mario Bros. (E)(Supremacy).nds","New Super Mario Bros.",Platform.NDS},{"The Legend of Zelda - Ocarina of Time (USA).z64","The Legend of Zelda: Ocarina of Time",Platform.N64},{"Final Fantasy VII (USA) (Disc 1).chd","Final Fantasy VII",Platform.PSX},{"God of War - Chains of Olympus (USA).iso","God of War: Chains of Olympus",Platform.PSP}};
  for (Object[] x:g){ File f=new File((String)x[0]); String r; try{ r=""+Covers.INSTANCE.find(new Game(f,(String)x[1],"",(Platform)x[2],(long)x[0].hashCode()&0xffffffffL,List.of(f))); }catch(Throwable e){r=e.toString();} System.out.println("TRY "+x[0]+": "+r); }
  System.exit(0); } }
