package pzhorde.core;
/** Выключатель для человека: файл pz-horde.off в папке игры. При старте — патч не ставится; на ходу — выключается и включается. */
final class Flag {
  static final java.io.File F=new java.io.File("pz-horde.off"); static boolean was; static String prev;
  static boolean off(){ try{ return F.exists(); }catch(Throwable t){ return false; } }
  /** раз в 30 кадров; при возврате — то, что было до выключения: модуль, отключённый из-за ошибок, сам не оживает */
  static void poll(){
    boolean o=off(); if(o==was) return; was=o;
    if(o){ prev=Switch.get(); Switch.set("all=0"); Log.i("=== TOGGLE(file) -> OFF ==="); }
    else { Switch.set(prev==null?"all=1":prev); Log.i("=== TOGGLE(file) -> ON ==="); }
  }
}
