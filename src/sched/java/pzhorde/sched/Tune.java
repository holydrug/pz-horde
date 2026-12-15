package pzhorde.sched;
import pzhorde.core.*; import zombie.GameWindow; import zombie.core.PerformanceSettings; import zombie.core.SpriteRenderer;
/** Автоподстройка под 60 FPS (Switch.tune) с ОТРИЦАТЕЛЬНОЙ обратной связью:
 *  при росте нагрузки load растёт (1.0 -> 3.5), периоды дальних РАСТУТ, а не сжимаются к 1.
 *  q: 0 — максимальная разгрузка, 1 — максимальная плавность. Ближайшие 24..60 и бьющие всегда каждый кадр. */
final class Tune {
  static final int NEAR=Cfg.near, FULL=Cfg.full;
  static float q=0.5f, f=FULL, work=12, wait, load=1f;
  static int r2=NEAR*5/2, r4=NEAR*13/2, r8=260, touch=60;
  static boolean was, far;
  static float hold, calm, max=130;

  static void frame(float frameMs){
    float w=SpriteRenderer.getWaitTime()/1e6f, g=GameWindow.updateTime/1e6f-w;
    if(g>0&&g<500) work+=(g-work)*0.08f;
    wait+=(w-wait)*0.08f;
    if(!Switch.tune||!Sched.on){
      if(was||!Switch.tune){ was=false; load=1f; set(0.5f,FULL); }
      return;
    }
    if(!was){ was=true; q=0.5f; f=FULL; load=1f; hold=0; calm=0; }
    float dt=Math.min(0.1f,frameMs/1000f);
    float T=1000f/Math.max(30,Math.min(Cfg.targetFps,PerformanceSettings.getLockFPS()));
    // Отрицательная обратная связь по игровому потоку (work vs 70-85% бюджета T):
    if(work>T*0.85f){
      float over=work/T-0.85f;
      q-=dt*Math.min(1.8f,over*3.0f+0.15f);
      load+=dt*Math.min(2.0f,over*2.5f+0.20f);
    } else if(work<T*0.70f){
      q+=dt*0.15f;
      load-=dt*0.35f;
    }
    q=q<0f?0f:q>1f?1f:q;
    load=load<1f?1f:load>3.5f?3.5f:load;
    // Поток рендера: если игра ждёт его и кадр длиннее цели — плавно уменьшаем число 3D-моделей
    if(wait>0.7f&&frameMs>T*1.06f){ f-=dt*35f; calm=0; }
    else if(wait<0.4f||frameMs<T*0.9f){ if((calm+=dt)>4f) f+=dt*8f; }
    else calm=0;
    float fMin=Math.min(40,FULL);
    f=f<fMin?fMin:f>FULL*2?FULL*2:f;
    if((hold-=dt)<=0){ hold=0.25f; set(q,(int)f); }
  }

  static final int SN=Switch.bit("near"), SF=Switch.bit("far");
  static void set(float q,int full){
    int nMin=(Switch.opt&SN)!=0?20:24;
    far=(Switch.opt&SF)!=0;
    touch=(Switch.opt&SN)!=0?25:48;
    Cfg.near=nMin+(int)(q*36); // 24..60 ближайших всегда каждый кадр
    Cfg.full=full;
    if(far){
      r2=45+(int)(q*180); r4=100+(int)(q*380); r8=240+(int)(q*500);
      max=55+q*165; // жёсткий потолок нефорсированных обновлений за кадр: 55..220
    } else {
      r2=60+(int)(q*200); r4=140+(int)(q*420); r8=300+(int)(q*500);
      max=65+q*155;
    }
  }
}
