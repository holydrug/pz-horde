package pzhorde.core;
import java.io.*; import java.lang.instrument.*; import java.security.*; import java.util.*;
/** Любая ошибка здесь = игра запускается как обычно, без патча. */
public final class Agent {
  static Instrumentation inst; static Map<String,byte[]> out=Map.of(); static volatile Map<String,byte[]> fresh=Map.of(); static String modules=""; static Patcher patcher; static Map<String,byte[]> orig=new HashMap<>(); public static volatile boolean active;
  public static void premain(String a,Instrumentation i){ long t=System.nanoTime(); inst=i;
    try{ if("0".equals(System.getProperty("horde.agent"))){ Log.i("агент выключен (-Dhorde.agent=0)"); return; }
      if(Flag.off()){ Log.i("выключен файлом pz-horde.off"); return; }
      List<String> mods=lines("horde/modules"); modules=String.join(",",mods); Map<String,byte[]> cache=new HashMap<>();
      Patcher p=new Patcher(n->cache.computeIfAbsent(n,Agent::res)); p.open(lines("horde/open")); p.modules(mods);
      Map<String,String> want=new HashMap<>(); for(String l:lines("horde/hash")){ String[] q=l.split(" "); if(q.length==2) want.put(q[0],q[1]); }
      List<String> bad=new ArrayList<>(); Set<String> all=new TreeSet<>(want.keySet()); all.addAll(p.classes()); for(String c:all){ byte[] b=cache.get(c); if(b==null){ b=res(c); if(b!=null&&p.classes().contains(c)) cache.put(c,b); } if(!Objects.equals(want.get(c),sha(b))) bad.add(c); } // и те, что правим, и те, что только вызываем
      if(!bad.isEmpty()){ if("warn".equals(System.getProperty("horde.hash"))) Log.i("хеши не совпали (стенд, продолжаю): "+bad); else { Log.i("игра обновилась, патч НЕ ставится. Не совпали классы: "+bad); return; } }
      Map<String,byte[]> r=p.build(); for(Class<?> c:i.getAllLoadedClasses()) if(r.containsKey(c.getName().replace('.','/'))) throw new IllegalStateException("класс загружен слишком рано: "+c.getName());
      for(String c:r.keySet()) orig.put(c,cache.get(c)); patcher=p; out=r; i.addTransformer(new T(),false); active=true;
      Log.i("патч установлен: модули "+modules+", классов "+r.size()+", сверено "+all.size()+", "+(System.nanoTime()-t)/1000000+" мс, "+Switch.get());
    }catch(Throwable e){ Log.e("патч НЕ установлен, игра работает как обычно",e); } }
  static final class T implements ClassFileTransformer {
    byte[] get(String n,Class<?> c){ if(n==null||c!=null) return null; return n.startsWith("pzhorde/")?fresh.get(n):out.get(n); }
    @Override public byte[] transform(java.lang.Module m,ClassLoader l,String n,Class<?> c,ProtectionDomain d,byte[] b){ byte[] r=get(n,c); if(r==null||n.startsWith("pzhorde/")) return r;
      byte[] o; synchronized(orig){ o=orig.remove(n); } if(o==null||Arrays.equals(o,b)) return r;
      // класс уже изменил другой Java-агент: его правки не затираем, а без наших крючков модули работать не могут — выключаемся до перезапуска игры
      Switch.lock(); Log.i("класс "+n+" уже изменён другим Java-агентом. Его правки оставлены, патч выключен: "+Switch.get());
      try{ return patcher.mild(n,b); }catch(Throwable t){ Log.e("класс "+n+" оставлен как есть",t); return null; } } }
  static byte[] res(String n){ try(InputStream s=ClassLoader.getSystemResourceAsStream(n+".class")){ return s==null?null:s.readAllBytes(); }catch(IOException e){ return null; } }
  static List<String> lines(String n) throws IOException { try(InputStream s=Agent.class.getClassLoader().getResourceAsStream(n)){ return s==null?List.of():Arrays.stream(new String(s.readAllBytes(),"UTF-8").split("\n")).map(String::trim).filter(x->!x.isEmpty()).toList(); } }
  static String sha(byte[] b){ if(b==null)return "-"; try{ return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }catch(Exception e){ throw new RuntimeException(e); } }
}
