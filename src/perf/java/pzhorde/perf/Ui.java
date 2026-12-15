package pzhorde.perf;
import pzhorde.core.*;
import zombie.GameWindow;
import zombie.core.Core;
/** Интерфейс рисуется в свою текстуру не чаще uiRenderFPS (настройка игры, 10–120). Если он съедает больше BUDGET мс на кадр, частота плавно падает, но не ниже MIN. */
public final class Ui {
  static final float BUDGET=2f,MIN=30f; static long t0; static float ms; public static float cap=120f; static boolean in;
  public static int fps(Core c){ int o=c.getOptionUIRenderFPS(); if(!Switch.perf||o<=MIN) return o; return Math.min(o,(int)cap); }
  public static boolean begin(boolean r,Core c){ if(r&&zombie.gameStates.IngameState.instance!=null&&GameWindow.states.current==zombie.gameStates.IngameState.instance){ t0=System.nanoTime(); in=true; } return r; }
  public static void end(Core c){ if(!in) return; in=false; float d=(System.nanoTime()-t0)/1e6f; if(d>50f) d=50f; ms+=(d-ms)*.05f; Stat.uiMs+=d; Stat.uiN++;
    float w=ms<.1f?120f:GameWindow.averageFPS*BUDGET/ms; w=w<MIN?MIN:w>120f?120f:w; cap+=(w-cap)*.05f; }
}
