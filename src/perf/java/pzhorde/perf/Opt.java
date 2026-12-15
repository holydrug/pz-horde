package pzhorde.perf;
import pzhorde.core.Switch;
/** Отдельные выключатели ускорений: при старте -Dhorde.perf.<имя>=0, на ходу Switch.set("<имя>=0"), все новые — "new=0". Номер бита = место в Switch.O. */
final class Opt {
  private static int bit(String n,int i){ return "0".equals(System.getProperty("horde.perf."+n))?0:1<<i; }
  /** не доказано замером: включается только -Dhorde.perf.<имя>=1 */
  private static int off(String n,int i){ return "1".equals(System.getProperty("horde.perf."+n))?1<<i:0; }
  private static final int START=bit("panels",0)|bit("cars",1)|bit("mask",2)|bit("tab",3)|bit("tick",4)|bit("tiles",5)|bit("cloth",6)|bit("loot",7)|bit("blood",8)|off("eyes",9)|off("mips",10)|off("beasts",11)|("0".equals(System.getProperty("horde.perf.pack"))?0:Switch.bit("pack"));
  static final int PANELS=1,CARS=2,MASK=4,TAB=8,TICK=16,TILES=32,CLOTH=64,LOOT=128,BLOOD=256,EYES=512,MIPS=1024,BEASTS=2048,PACK=Switch.bit("pack");
  static boolean on(int b){ return Switch.perf&&(Switch.opt&START&b)!=0; }
}
