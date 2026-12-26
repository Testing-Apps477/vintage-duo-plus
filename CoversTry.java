import java.io.File; import java.util.*; import com.khumam.gbaduo.library.*; import desktop.*;
/** The app's own cover search, without any SteamGridDB key. */
public class CoversTry { public static void main(String[] a) throws Exception {
  Object[][] g={
  {"Legend of Zelda, The (USA) (Rev 1).nes","The Legend of Zelda",Platform.NES},{"Super Metroid (Japan, USA) (En,Ja).sfc","Super Metroid",Platform.SNES},
  {"Tetris (World) (Rev 1).gb","Tetris",Platform.GB},{"Pokemon - Crystal Version (USA, Europe) (Rev 1).gbc","Pokemon: Crystal Version",Platform.GBC},
  {"Fire Emblem (USA, Australia).gba","Fire Emblem",Platform.GBA},{"Metroid Fusion (USA).gba","Metroid Fusion",Platform.GBA},
  {"0479 - New Super Mario Bros. (E)(Supremacy).nds","New Super Mario Bros.",Platform.NDS},{"The Legend of Zelda - Ocarina of Time (USA).z64","The Legend of Zelda: Ocarina of Time",Platform.N64},
  {"Final Fantasy VII (USA) (Disc 1).chd","Final Fantasy VII",Platform.PSX},{"God of War - Chains of Olympus (USA).iso","God of War: Chains of Olympus",Platform.PSP},{"No Such Game At All (USA).gba","No Such Game At All",Platform.GBA}};
  for (Object[] x:g){ File f=new File((String)x[0]); String r; long t=System.currentTimeMillis(); Game m=new Game(f,(String)x[1],"",(Platform)x[2],(long)x[0].hashCode()&0xffffffffL,List.of(f)); try{ r=""+Covers.INSTANCE.find(m); var p=Covers.INSTANCE.load(m); if(p!=null) r+=" "+p.getWidth()+"x"+p.getHeight(); }catch(Throwable e){r=e.toString();} System.out.println("TRY "+x[0]+": "+r+" "+(System.currentTimeMillis()-t)+" ms"); }
  try { org.jetbrains.skia.Surface.Companion.makeRasterN32Premul(4,4); System.out.println("TRY skia ok"); } catch(Throwable e){System.out.println("TRY skia "+e+" "+e.getCause());}
  var L=LibretroCollection.INSTANCE; for (Platform p: Platform.values()) try { var t=L.titles(p); System.out.println("TRY list "+p+" "+t.size()+" "+t.subList(0,Math.min(2,t.size()))+" "+t.stream().filter(s->s.matches("(Super Metroid|Metroid Fusion|Tetris \\(|God of War|Final Fantasy VII \\().*")).limit(6).toList()); } catch(Throwable e){System.out.println("TRY list "+p+" "+e);}
  for (String s: new String[]{"Metroid Fusion (USA)","Fire Emblem (USA, Australia)"}) try { byte[] b=L.picture(s,Platform.GBA); System.out.println("TRY pic "+s+" "+b.length+" "+new String(b,0,Math.min(60,b.length),"ISO-8859-1").replaceAll("[^ -~]",".")); } catch(Throwable e){System.out.println("TRY pic "+s+" "+e);}
  int n=0; if (new File(System.getenv("VINTAGE_DUO_HOME"),"covers").isDirectory()) for (File f: new File(System.getenv("VINTAGE_DUO_HOME"),"covers").listFiles()) { var i=javax.imageio.ImageIO.read(f); if(i==null) continue; var o=new java.awt.image.BufferedImage(160,160*i.getHeight()/i.getWidth(),1); o.createGraphics().drawImage(i,0,0,160,o.getHeight(),null); var b=new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(o,"jpg",b); System.out.println("PICTURE c"+(n++)+" "+Base64.getEncoder().encodeToString(b.toByteArray())); }
  for (File f: new File(System.getenv("VINTAGE_DUO_HOME"),"cover-lists").listFiles()) System.out.println("TRY list "+f.getName()+" "+java.nio.file.Files.readAllLines(f.toPath()).size());
  System.exit(0); } }
