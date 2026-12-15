package pzhorde.core;
import zombie.characters.IsoZombie;
/** Наши данные о зомби (поле IsoZombie.horde$). Пишет sched, остальные читают. */
public final class Z {
  public static final int MODEL=0, IMPOSTOR=1, NONE=2;
  public int period=1; public boolean due=true, forced; public int rank; public float dist2;
  public boolean onScreen=true; public int draw=MODEL;
  public float sx,sy,sz; public int lastFrame;
  /** сколько раз в секунду нужны новая поза и картинка (пишет sched): 15 — первые 100 видимых, 10 — до 350-го, 5 — остальные; 0 — не виден или правка pose выключена */
  public float hz;
  /** последний кадр, когда нарисован настоящей моделью */
  public int modelAt=-100;
  public Object r,a,s;
  public static Z of(IsoZombie z){ Object o=z.horde$; return o!=null?(Z)o:make(z); }
  private static Z make(IsoZombie z){ Z n=new Z(); n.sx=z.getX(); n.sy=z.getY(); n.sz=z.getZ(); z.horde$=n; return n; }
}
