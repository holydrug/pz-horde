package pzhorde.core;
/** Выключатели модулей. set() можно звать из любого потока, применяется в начале следующего кадра. */
public final class Switch {
  public static volatile boolean sched, render, anim, tune, perf;
  /** растёт при каждом применённом изменении */
  public static volatile int epoch;
  static String pend; static volatile boolean locked; static int dead; // dead: биты модулей, выключенных из-за ошибок
  static final String[] N={"sched","render","anim","tune","perf"};
  /** отдельные ускорения perf, на ходу: "panels=0"; "new=0" — все сразу; all=... трогает и их. Бит i — O[i] */
  static final String[] O={"panels","cars","mask","tab","tick","tiles","cloth","loot","blood","eyes","mips","beasts","touch","push","see","near","far","gibs","mdl","pack","pose","glide","turn","atlas","thin","hzlow","first","fast"};
  /** номер бита по имени: модулю не надо знать порядок */
  public static int bit(String k){ for(int n=0;n<O.length;n++) if(O[n].equals(k)) return 1<<n; throw new IllegalArgumentException(k); }
  /** не доказано замером: all=1 их не включает, только "near=1" по имени */
  private static final int RAW=bit("near")|bit("far")|bit("gibs")|bit("mdl")|bit("hzlow");
  public static volatile int opt=~RAW;
  static { String s=System.getProperty("horde"); if(s==null||s.isBlank()||s.equals("on")||s.equals("all")) put("all=1"); else if(!s.equals("off")) for(String m:s.split(",")) put(m.trim()+(m.contains("=")?"":"=1")); }
  /** "all=0", "sched=1,render=0" */
  public static synchronized void set(String s){ pend=pend==null?s:pend+","+s; }
  static void apply(){ if(pend!=null) synchronized(Switch.class){ String s=pend; pend=null; String a=get(); put(s); if(!a.equals(get())){ epoch++; Log.i("выключатели: "+get()); } } }
  private static void put(String s){ for(String p:s.split(",")){ int i=p.indexOf('='); if(i<0) continue; String k=p.substring(0,i).trim(); boolean v=p.substring(i+1).trim().equals("1"); for(int n=0;n<N.length;n++) if(k.equals("all")||k.equals(N[n])) one(n,v); for(int n=0;n<O.length;n++) if(k.equals("all")&&v||k.equals("new")||k.equals(O[n])) opt=v&&((RAW>>n&1)==0||k.equals(O[n]))?opt|1<<n:opt&~(1<<n); } }
  private static void one(int n,boolean v){ if(locked) v=false; if(v) dead&=~(1<<n); switch(n){ case 0->sched=v; case 1->render=v; case 2->anim=v; case 3->tune=v; case 4->perf=v; } }
  /** навсегда до перезапуска игры: классы игры правит ещё кто-то */
  static synchronized void lock(){ locked=true; for(String m:N) kill(m); }
  /** true — был включён. "core" — общий для всех код, без него выключаем всё */
  static synchronized boolean kill(String m){ String a=get(); for(int n=0;n<N.length;n++) if(N[n].equals(m)||m.equals("core")){ dead|=1<<n; switch(n){ case 0->sched=false; case 1->render=false; case 2->anim=false; case 3->tune=false; case 4->perf=false; } } if(a.equals(get())) return false; epoch++; return true; }
  public static String get(){ StringBuilder b=new StringBuilder(); boolean[] v={sched,render,anim,tune,perf}; for(int n=0;n<N.length;n++){ if(n>0)b.append(','); b.append(N[n]).append('=').append(v[n]?1:0); if((dead>>n&1)!=0)b.append("(ошибки)"); } for(int n=0;n<O.length;n++) if((opt>>n&1)==0) b.append(',').append(O[n]).append("=0"); if(locked) b.append(" — заперто: чужие правки классов"); return b.toString(); }
}
