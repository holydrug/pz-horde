package pzhorde.core;
import zombie.GameWindow;
import zombie.core.SpriteRenderer;
public final class Frame {
  public static int no; public static int zombies, visible;
  /** начало кадра игрового потока: здесь и только здесь меняются выключатели */
  public static void begin(){
    no++;
    long w=GameWindow.updateTime-SpriteRenderer.getWaitTime();
    if(w>0) Metrics.mainSample(w);
    if(no==1){ Log.i("работает [build="+Metrics.BUILD+"]: "+Switch.get()); Watch.start(); }
    if(no%30==1){ boolean w0=Flag.was; Flag.poll(); if(Flag.was!=w0) Watch.flushNow(); }
    HotToggle.poll();
    Watch.frame();
    Switch.apply();
    Err.frame();
  }
}
