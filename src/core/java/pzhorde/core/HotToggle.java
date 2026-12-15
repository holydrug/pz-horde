package pzhorde.core;
import zombie.GameWindow;
import zombie.characters.*;
import zombie.core.Core;
import zombie.gameStates.IngameState;
import zombie.input.GameKeyboard;
/** Безопасный горячий переключатель OFF/ON в игре: Ctrl+Shift+F9 (вне ввода текста). */
public final class HotToggle {
  private static boolean keyWas;
  private static String prev;
  private static final int K_CTRL=29, K_SHIFT=42, K_F9=67;

  static boolean anyOn(){ return Switch.sched||Switch.render||Switch.anim||Switch.tune||Switch.perf; }

  static void poll(){
    try{
      if(IngameState.instance==null||GameWindow.states.current!=IngameState.instance){ keyWas=false; return; }
      if(Core.currentTextEntryBox!=null&&Core.currentTextEntryBox.isDoingTextEntry()){ keyWas=false; return; }
      boolean down=GameKeyboard.isKeyDownRaw(K_CTRL)&&GameKeyboard.isKeyDownRaw(K_SHIFT)&&GameKeyboard.isKeyDownRaw(K_F9);
      if(down&&!keyWas){ keyWas=true; toggle("hotkey Ctrl+Shift+F9"); }
      else if(!down){ keyWas=false; }
    }catch(Throwable ignored){}
  }

  public static void toggle(String source){
    Watch.flushNow();
    boolean turningOff=anyOn();
    if(turningOff){
      prev=Switch.get();
      Switch.set("all=0");
      Log.i("=== HOT TOGGLE ("+source+") -> OFF [build="+Metrics.BUILD+"] ===");
    } else {
      Switch.set(prev==null?"all=1":prev);
      Log.i("=== HOT TOGGLE ("+source+") -> ON [build="+Metrics.BUILD+"] ===");
    }
    try{
      IsoPlayer p=IsoPlayer.players[0];
      if(p!=null) HaloTextHelper.addTextWithArrow(p, turningOff?"pz-horde: OFF":"pz-horde: ON", !turningOff, turningOff?HaloTextHelper.COLOR_RED:HaloTextHelper.COLOR_GREEN);
    }catch(Throwable ignored){}
  }
}
