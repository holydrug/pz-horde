package pzhorde.core;
import java.io.*; import java.nio.charset.StandardCharsets; import java.nio.file.*;
/** Пишет в консоль и в файл Zomboid/pz-horde.log: при обычном запуске игры консоли нет. Прошлый запуск лежит в pz-horde.prev.log, предел 3 МБ. Имена, адреса и пути сюда не писать. */
public final class Log {
  private static final int MAX=3<<20; private static OutputStream f; private static int size; private static boolean tried;
  public static void i(String s){ System.out.println("[horde] "+s); file(s); }
  public static void e(String s,Throwable t){ StringWriter w=new StringWriter(); if(t!=null)t.printStackTrace(new PrintWriter(w)); i("ОШИБКА "+s+(t==null?"":"\n"+w)); }
  private static synchronized void file(String s){ try{
      if(!tried){ tried=true; if(System.getProperty("horde.test")!=null) return; // пробный запуск установщика журнал не трогает
        Path d=Path.of(System.getProperty("horde.logdir",System.getProperty("user.home")+File.separator+"Zomboid")), p=d.resolve("pz-horde.log"); Files.createDirectories(d);
        if(Files.exists(p)) Files.move(p,d.resolve("pz-horde.prev.log"),StandardCopyOption.REPLACE_EXISTING); f=Files.newOutputStream(p); }
      if(f==null||size>MAX) return; byte[] b=(java.time.LocalTime.now().withNano(0)+" "+s+"\r\n").getBytes(StandardCharsets.UTF_8); size+=b.length; f.write(b); f.flush();
    }catch(Throwable t){ f=null; } }
}
