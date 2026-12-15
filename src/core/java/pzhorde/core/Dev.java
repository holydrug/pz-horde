package pzhorde.core;
import java.io.*; import java.lang.instrument.*; import java.util.*; import java.util.jar.*;
/** Горячая замена кода на стенде: меняются только тела методов классов pzhorde.*. */
public final class Dev {
  public static String reload(String jar){ try{ if(Agent.inst==null||!Agent.active) return "ERR агент не активен"; Map<String,byte[]> n=new HashMap<>(); Map<String,String> res=new HashMap<>();
      try(JarFile j=new JarFile(jar)){ for(var en=j.entries();en.hasMoreElements();){ var e=en.nextElement(); try(InputStream s=j.getInputStream(e)){ if(e.getName().endsWith(".class")) n.put(e.getName().substring(0,e.getName().length()-6),s.readAllBytes()); else if(e.getName().startsWith("horde/")) res.put(e.getName(),new String(s.readAllBytes(),"UTF-8").trim()); } } }
      for(String r:new String[]{"horde/modules","horde/open","horde/patched"}){ String was=String.join("\n",Agent.lines(r)); if(!was.equals(res.getOrDefault(r,""))) return "ERR нужен перезапуск: изменился "+r; }
      List<ClassDefinition> d=new ArrayList<>(); Set<String> loaded=new HashSet<>(); for(Class<?> c:Agent.inst.getAllLoadedClasses()){ String k=c.getName().replace('.','/'); if(!k.startsWith("pzhorde/")||c.isArray()||c.isHidden()) continue; byte[] b=n.get(k); if(b==null) continue; loaded.add(k); byte[] old=Agent.fresh.containsKey(k)?Agent.fresh.get(k):Agent.res(k); if(!Arrays.equals(old,b)) d.add(new ClassDefinition(c,b)); }
      Agent.inst.redefineClasses(d.toArray(new ClassDefinition[0])); Map<String,byte[]> f=new HashMap<>(Agent.fresh); f.putAll(n); Agent.fresh=f; boolean isNew=false; for(String k:n.keySet()) if(Agent.res(k)==null) isNew=true; if(isNew) Agent.inst.appendToSystemClassLoaderSearch(new JarFile(jar));
      Log.i("перезагружено классов: "+d.size()); return "ok "+d.size();
    }catch(UnsupportedOperationException e){ return "ERR нужен перезапуск: изменилась структура классов: "+e.getMessage(); }catch(Throwable t){ Log.e("reload",t); return "ERR "+t; } }
}
