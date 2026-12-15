package pzhorde.render;
import java.util.ArrayList;
import org.joml.Vector3f;
import pzhorde.core.*;
import zombie.IndieGL;
import zombie.ai.states.FakeDeadZombieState;
import zombie.characters.*;
import zombie.core.*;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.core.skinnedmodel.model.*;
import zombie.core.textures.*;
import zombie.debug.DebugOptions;
import zombie.iso.*;
import zombie.iso.fboRenderChunk.*;
import zombie.iso.objects.ShadowParams;

/** Игровой поток: кто модель, кто картинка, какие картинки обновить в этом кадре.
 *  Жёсткие инварианты против мерцаний (0 вытеснений, 0 чужих спрайтов, 0 скрытий):
 *  1) Пока у зомби нет готовой СВОЕЙ картинки (s.ready), он всегда рисуется честной 3D-моделью.
 *  2) Занятые страницы и слоты НИКОГДА не вытесняются; освобождённые слоты ждут 5 кадров (Page.retire).
 *  3) Единый контракт Z.draw со Sched (без перезаписи d.draw в обход Bones/Act).
 *  4) Отрицательная обратная связь по бюджету ребейков (при росте frameMs бюджет снижается). */
public final class Crowd {
  public static volatile int budget=20, maxPages=Math.max(4,Integer.getInteger("horde.pages",12));
  static final float TILE_MS=Integer.getInteger("horde.tilems10",14)/10f;
  static final int MAXT=Integer.getInteger("horde.tiles",48);
  public static volatile int impostors, models, updated; public static long gameNs;
  static final ArrayList<Page> pages=new ArrayList<>();
  static final int TURNBIT=Switch.bit("turn");
  private static boolean turn; private static long now; static int due, lateDue, turned; static long tileGameNs;
  private static Object world; private static int sweep;
  private static IsoZombie[] cz=new IsoZombie[1024]; private static Slot[] cs=new Slot[1024]; private static int[] score=new int[1024]; private static int nc;
  private static final int[] hist=new int[256], dist=new int[512], fh=new int[64];
  static final int FIRSTBIT=Switch.bit("first"); static boolean first;
  private static int far(Z z){ return Math.min(63,(int)(Math.sqrt(z.dist2)*1.5)); }
  private static float fullDist2=400, nextFull2=400; private static int level;
  private static final ColorInfo inf=new ColorInfo(); private static final Vector2 v2=new Vector2(); private static final Vector3f fwd=new Vector3f();
  private static final ShadowParams sp=new ShadowParams(1,1,1);

  /** true — толпу нарисовали мы, метод игры не нужен */
  public static boolean renderMovingObjects(FBORenderCell cell){
    if(!Switch.render||IsoPlayer.numPlayers>1||cell.renderDebugChunkState||CrowdDrawer.broken||!healthy()){ if(!pages.isEmpty()&&++idle>600) free(); return false; } idle=0;
    long t0=System.nanoTime(); CrowdDrawer d=CrowdDrawer.alloc(); boolean sent=false;
    cell.renderTranslucentOnly=true; cur=null; Lazy.open=true;
    try { begin(); Texture st=FBORenderShadows.getInstance().dropShadow; if(st!=null&&st.isReady()){ d.shTex=st; cur=d; }
      for(IsoMovingObject o:IsoWorld.instance.getCell().getObjectList()) try { one(cell,o,d); } catch(Throwable t){ Err.hit("render","object",t); }
      finish(d); sent=true; }
    catch(Throwable t){ fail("renderMovingObjects",t); if(!sent) CrowdDrawer.drop(d); }
    cur=null; Lazy.flush(); cell.renderTranslucentOnly=false; SpriteRenderer.instance.renderQueued();
    gameNs+=System.nanoTime()-t0; if(STAT>0&&++gf>=STAT) stat(); return true;
  }

  private static volatile int fails; private static volatile long pause; private static int epoch;
  private static long lastFail;
  static synchronized void fail(String where,Throwable t){ long n=System.nanoTime(); if(n-lastFail>60_000_000_000L) fails=0; lastFail=n; Err.hit("render",where,t); pause=System.nanoTime()+2_000_000_000L; if(++fails==3){ Switch.set("render=0"); Log.i("render: три сбоя за минуту, толпу дальше рисует игра"); } }
  private static boolean healthy(){ if(epoch!=Switch.epoch){ epoch=Switch.epoch; if(fails>=3){ fails=0; pause=0; } } if(pause==0) return true; if(System.nanoTime()<pause) return false; pause=0; reset(); return true; }
  private static int idle;
  private static void free(){ idle=0; for(Page p:pages){ p.releaseAll(); CrowdDrawer.trash.add(p); } Log.i("render: страниц освобождено "+pages.size()); pages.clear();
    zombie.core.opengl.RenderThread.queueInvokeOnRenderContext(()->{ try{ CrowdDrawer.sweep(); }catch(Throwable t){ Err.hit("render","освобождение",t); } }); }
  static { World.onExit("render",()->{ if(!pages.isEmpty()) free(); cur=null; world=null; starved=false; java.util.Arrays.fill(cz,null); java.util.Arrays.fill(cs,null); nc=nImp=0; }); }
  private static void reset(){ for(Page p:pages) p.releaseAll(); }

  private static final int STAT=Integer.getInteger("horde.render.stat",0); static final boolean TIMED=STAT>0; private static int gf;
  private static void stat(){ int r=Math.max(1,CrowdDrawer.rframes); Log.i(String.format(java.util.Locale.ROOT,"render: игра %.2f мс, поток рендера %.2f мс (картинки %.2f, ждали кости %.2f), картинок %d, моделей %d, обновлено %d (предел %d, %.0f мкс/шт, уровень %d), страниц %d, пропусков %d",gameNs/1e6/gf,CrowdDrawer.renderNs/1e6/r,CrowdDrawer.tileNs/1e6/r,CrowdDrawer.waitNs/1e6/r,impostors,models,updated,budget,CrowdDrawer.tileUs,level,pages.size(),CrowdDrawer.drops));
    due=turned=lateDue=0; tileGameNs=0; Atlas.parts=Atlas.draws=Atlas.pals=Atlas.old=0;
    gf=0; gameNs=0; CrowdDrawer.renderNs=CrowdDrawer.tileNs=CrowdDrawer.waitNs=0; CrowdDrawer.rframes=0; }

  private static float depth(float x,float y,float z){ return depth0-(x+y)*0.0014433542f-z*0.0028867084f; }
  private static float depth0;
  private static CrowdDrawer cur;
  public static boolean addShadow(FBORenderShadows me,float x,float y,float z,Vector3f f,float w,float fm,float bm,float r,float g,float b,float a,boolean animal){
    CrowdDrawer d=cur; if(d==null) return false; a*=(r+g+b)*0.22f; if(a<=0.004f) return true;
    IsoGridSquare sq=IsoWorld.instance.currentCell.getGridSquare((double)x,(double)y,(double)z); if(sq!=null&&sq.getSlopedSurfaceDirection()!=null) return false;
    if(!animal){ w=Math.max(w,0.65f); fm=Math.max(fm,0.65f); bm=Math.max(bm,0.65f); }
    float l=(float)Math.sqrt(f.x*f.x+f.y*f.y); if(l<1e-4f) return true;
    float dep=depth(x,y,z)+(x+y<camX+camY?-1.4e-4f:-1.5e-4f);
    d.shadow(x-camX,y-camY,z,dep,f.x/l,f.y/l,w,fm*l,bm*l,a); return true;
  }

  private static int pi; private static float camX,camY,jx,jy; private static int nImp,nMod; private static boolean shadows,sched; private static int fno;
  static final int FULL=Integer.getInteger("horde.render.full",56);
  private static void begin(){
    fno=Frame.no; Object w=IsoWorld.instance.getCell(); if(w!=world){ world=w; reset(); }
    for(int i=0;i<pages.size();i++) pages.get(i).drainRetired(fno);
    pi=IsoCamera.frameState.playerIndex; camX=IsoCamera.frameState.camCharacterX; camY=IsoCamera.frameState.camCharacterY;
    float fx=(float)Math.floor(camX), fy=(float)Math.floor(camY); depth0=0; depth0=IsoDepthHelper.getSquareDepthData((int)fx,(int)fy,fx,fy,0).depthStart-depth(fx,fy,0);
    PlayerCamera c=IsoCamera.cameras[pi]; jx=c.fixJigglyModelsSquareX; jy=c.fixJigglyModelsSquareY;
    // Гистерезис уровней зума: избегаем дребезга на границах 0.8 / 1.05 / 1.55
    float zoom=Core.getInstance().getZoom(pi);
    int lv=level;
    if(zoom<=0.72f) lv=0;
    else if(zoom<=0.98f) lv=lv==0&&zoom<=0.84f?0:1;
    else if(zoom<=1.45f) lv=lv==1&&zoom<=1.12f?1:2;
    else lv=lv==2&&zoom<=1.62f?2:3;
    int need=Math.max(Frame.visible,Math.max(nImp,nc));
    while(lv<3&&need>Page.cap(lv)*(maxPages/2)) lv++;
    level=lv;
    if(starved){ starved=false; stuck=fno+30; recycle(); }
    now=System.nanoTime(); turn=(Switch.opt&TURNBIT)!=0; first=(Switch.opt&FIRSTBIT)!=0;
    float rawMs=lastNs==0?16.7f:Math.min(80f,(now-lastNs)/1e6f); lastNs=now;
    frameMs+=(rawMs-frameMs)*0.08f;
    // Отрицательная обратная связь по бюджету картинок: при росте frameMs (>18 мс) ребейков МЕНЬШЕ, а не 220!
    float ms=TILE_MS;
    if(frameMs<14.5f) ms+=Math.min(1.5f,(14.5f-frameMs)*0.3f);
    else if(frameMs>18.0f) ms*=Math.max(0.35f,16.5f/frameMs);
    budget=Math.max(6,Math.min(MAXT,(int)(ms*1000f/Math.max(25f,CrowdDrawer.tileUs))));
    nc=nImp=nMod=0; shadows=DebugOptions.instance.terrain.renderTiles.shadows.getValue(); sched=Switch.sched;
    if(!sched){
      int full=Math.min(Cfg.full,level==3?FULL/2:FULL), n=0, k=0;
      for(;k<512;k++){ n+=dist[k]; if(n>full) break; }
      nextFull2=n>full?k*k/256f:Float.MAX_VALUE; java.util.Arrays.fill(dist,0);
      if(nextFull2<fullDist2*0.88f||nextFull2>fullDist2*1.12f) fullDist2=nextFull2;
    }
  }

  private static void one(FBORenderCell cell,IsoMovingObject o,CrowdDrawer d){
    if(!(o instanceof IsoZombie zb)||o.getClass()!=IsoZombie.class){ cell.renderMovingObject(o); return; }
    IsoGridSquare sq=zb.getCurrentSquare(); if(sq==null||!zb.isOnScreen()||sq.getLightInfo(pi)==null||!cell.shouldRenderSquare(sq)) return;
    Z z=Z.of(zb); float x,y,zz;
    if(sched){ x=z.sx; y=z.sy; zz=z.sz; } else { x=zb.getX(); y=zb.getY(); zz=zb.getZ(); }
    int draw;
    if(sched){
      // Единый контракт: доверяем решению Sched.scan()
      draw=z.draw;
    } else {
      float dx=x-camX, dy=y-camY, d2=dx*dx+dy*dy; z.dist2=d2; dist[Math.min(511,(int)(Math.sqrt(d2)*16))]++;
      // Гистерезис 3D <-> импостор: 0.85..1.15 по fullDist2
      draw=(z.draw==Z.IMPOSTOR)?(d2>fullDist2*0.85f?Z.IMPOSTOR:Z.MODEL):(d2>fullDist2*1.15f?Z.IMPOSTOR:Z.MODEL);
      z.draw=draw;
    }
    if(zb.isAlphaAndTargetZero(pi)) return;
    Slot s=(Slot)z.r; if(s!=null&&(s.zombie!=zb||s.z!=z)) z.r=s=null;
    boolean ownReady=s!=null&&s.ready&&!s.bad;
    // Если Sched.scan() посчитал зомби вне экрана (напр. на кадре резкого зума), но у него уже есть своя готовая картинка — показываем её, не сбрасывая толпу в 3D-модели
    if(sched&&draw==Z.NONE&&ownReady) draw=Z.IMPOSTOR;
    // Без активной модели: если есть СВОЯ готовая картинка и зомби импостор — рисуем её (без силуэта); иначе честный путь игры
    if(!zb.hasActiveModel()){
      if(draw==Z.IMPOSTOR&&ownReady&&!zb.isHighlighted()&&!zb.isBeingGrappled()&&zb.vehicle4testCollision==null&&!zb.isOnFire()&&!zb.isOnFloor()&&!zb.isProne()&&!zb.isRagdollSimulationActive()&&!zb.isCurrentState(FakeDeadZombieState.instance())){
        quad(d,zb,z,s,sq,x,y,zz); s.seen=fno; return;
      }
      model(cell,zb); return;
    }
    if(draw!=Z.IMPOSTOR||zb.isHighlighted()||zb.isBeingGrappled()||zb.vehicle4testCollision!=null||!simple(zb)){ model(cell,zb); return; }
    if(s!=null&&s.bad){ model(cell,zb); return; }
    s=settle(s,z);
    if(s!=null&&s.next!=null){ quad(d,zb,z,s,sq,x,y,zz); s.seen=fno; return; } // старая готовая картинка держится, пока новая рисуется
    if(s!=null&&s.miss&&s.ready){ s.miss=false; s.drawn=fno-30; s.at=0; }
    // Если своей готовой картинки ещё нет — ставим в очередь на первую отрисовку, но в ЭТОМ кадре рисуем 3D-модель!
    boolean hasOwnReady=s!=null&&s.ready;
    if(hasOwnReady&&fit(s)&&sched&&z.lastFrame<=s.drawn&&!(turn&&z.hz>0)){ quad(d,zb,z,s,sq,x,y,zz); s.seen=fno; return; }
    int tsc=-1;
    if(hasOwnReady&&turn&&z.hz>0&&fit(s)&&sched){ tsc=due(zb,z,s); if(tsc==0){ quad(d,zb,z,s,sq,x,y,zz); s.seen=fno; return; } due++; }
    if(nc==cz.length){ int n=nc*2; cz=java.util.Arrays.copyOf(cz,n); cs=java.util.Arrays.copyOf(cs,n); score=java.util.Arrays.copyOf(score,n); }
    cz[nc]=zb; cs[nc]=hasOwnReady?s:null;
    int sc;
    if(!hasOwnReady){ sc=255; }
    else if(tsc>0){ sc=tsc; }
    else { int age=fno-s.drawn; sc=(int)Math.min(254f,age*(2f+900f/(z.dist2+60f))); if(!fit(s)) sc=Math.min(254,sc+40); }
    score[nc++]=sc;
  }

  private static int due(IsoZombie zb,Z z,Slot s){
    float need=(now-s.at)*1e-9f*z.hz; boolean pose=z.lastFrame>s.drawn; float a=0; AnimationPlayer p=zb.getAnimationPlayer();
    if(p!=null){ a=Math.abs(p.getRenderedAngle()-s.ang)%6.2831855f; if(a>3.1415927f) a=6.2831855f-a; }
    boolean rot=a>(z.hz>5?0.3f:0.45f); if(rot) turned++;
    if(!rot&&(!pose||need<0.75f)) return 0;
    return Math.max(1,Math.min(254,(int)((need+(rot?1f+a:0f))*50f)));
  }

  private static int stuck;
  private static boolean fit(Slot s){ return s.page.level==level||fno<stuck; }
  private static Slot settle(Slot s,Z z){
    if(s==null||s.next==null) return s;
    Slot n=s.next;
    if(n.gen!=s.nextGen){ s.next=null; return s; }
    if(n.ready){ s.next=null; s.page.retire(s,fno); z.r=n; return n; }
    if(n.miss||n.bad||fno-n.drawn>30){ s.next=null; n.page.retire(n,fno); }
    return s;
  }
  private static void model(FBORenderCell cell,IsoZombie zb){ nMod++; Z.of(zb).modelAt=fno; cell.renderMovingObject(zb); }

  private static boolean simple(IsoZombie z){
    return z.hasActiveModel()&&z.legsSprite.modelSlot.model.object!=null&&z.hasAnimationPlayer()&&z.getAnimationPlayer().isReady()&&!z.isOnFire()&&!z.isOutlineHighlight(pi)&&z.getDoRender()&&!z.isSpriteInvisible()
      &&z.getVehicle()==null&&(z.attachedAnimSprite==null||z.attachedAnimSprite.isEmpty())&&!z.isRagdollSimulationActive()&&!z.isOnFloor()&&!z.isProne()&&z.getPrimaryHandItem()==null&&z.getSecondaryHandItem()==null&&!z.isCurrentState(FakeDeadZombieState.instance());
  }

  private static boolean ordered(Slot o){ return o!=null&&!o.ready&&fno-o.drawn<8; }

  private static void finish(CrowdDrawer d){
    java.util.Arrays.fill(hist,0); for(int i=0;i<nc;i++) hist[score[i]]++;
    int left=budget, thr=255, over=0; for(int k=254;k>0;k--){ if(hist[k]>0){ if(left<=0) break; thr=k; over=left; left-=hist[k]; } }
    int atThr=over, news=Math.min(Math.max(8,budget),CrowdDrawer.newMax); boolean cam=IsoCamera.getCameraCharacter()!=IsoPlayer.getInstance();
    int fthr=64, fat=0;
    if(first&&hist[255]>0){ int nf=0; java.util.Arrays.fill(fh,0); for(int i=0;i<nc;i++) if(score[i]==255){ Z z=Z.of(cz[i]); if(!ordered((Slot)z.r)){ fh[far(z)]++; nf++; } }
      if(nf>news){ int l=news; for(int k=0;k<64;k++){ if(fh[k]>=l){ fthr=k; fat=l; break; } l-=fh[k]; } } }
    FBORenderCell cell=FBORenderCell.instance; IndieGL.glDepthMask(true);
    for(int i=0;i<nc;i++){
      IsoZombie zb=cz[i]; cz[i]=null; Slot s=cs[i]; cs[i]=null; Z z=Z.of(zb); int sc=score[i]; boolean upd;
      if(cam) zb.setAlphaAndTarget(1f);
      if(sc==255){
        // У зомби НЕТ готовой своей картинки: пробуем заказать (если есть бюджет и слот), но рисуем честную 3D-модель!
        Slot o=(Slot)z.r;
        boolean skipOrder=ordered(o);
        if(!skipOrder&&first){ int k=far(z); skipOrder=k>fthr||(k==fthr&&fat--<=0); }
        if(!skipOrder&&news-->0){
          Slot n=(o!=null&&o.zombie==zb&&o.page.level==level)?o:null;
          if(n==null){
            n=take(level);
            if(n!=null){
              if(o!=null&&o.zombie==zb) o.page.retire(o,fno);
              n.zombie=zb; n.z=z; n.drawn=0; n.ready=false; z.r=n;
            }
          }
          if(n!=null){ n.seen=fno; tile(d,zb,n); }
        } else if(o!=null&&o.zombie==zb){ o.seen=fno; }
        // ВСЕГДА честная 3D-модель до готовности СВОЕЙ картинки (0 foreign_lend, 0 hidden_quads!)
        model(cell,zb);
        continue;
      }
      // Здесь s != null && s.ready (своя готовая картинка есть!)
      upd=sc>thr||(sc==thr&&atThr-->0);
      if(upd){
        if(!fit(s)&&s==z.r){
          // Нужен новый уровень зума: заказываем в s.next, продолжая показывать готовую s!
          Slot n=take(level);
          if(n!=null){ n.zombie=zb; n.z=z; n.ready=false; n.seen=fno; s.next=n; s.nextGen=n.gen; tile(d,zb,n); }
          s.seen=fno; show(d,zb,z,s); continue;
        }
        long tg=STAT>0?System.nanoTime():0; tile(d,zb,s); if(STAT>0) tileGameNs+=System.nanoTime()-tg;
      } else if(turn) lateDue++;
      s.seen=fno; show(d,zb,z,s);
    }
    sweep(d); impostors=nImp; models=nMod; updated=d.jobs; Metrics.models3d=nMod; Metrics.impostors=nImp; d.submit();
  }

  private static void show(CrowdDrawer d,IsoZombie zb,Z z,Slot s){ IsoGridSquare sq=zb.getCurrentSquare(); if(sched) quad(d,zb,z,s,sq,z.sx,z.sy,z.sz); else quad(d,zb,z,s,sq,zb.getX(),zb.getY(),zb.getZ()); }

  private static float frameMs=16.7f; private static long lastNs;
  private static boolean starved;
  /** Переразмечаем ТОЛЬКО полностью пустую и отстоявшуюся (>10 кадров) страницу чужого уровня */
  private static void recycle(){
    int b=-1;
    for(int i=0;i<pages.size();i++){ Page p=pages.get(i); if(p.level!=level&&p.isFullyEmpty()&&fno-p.emptySince>10){ b=i; break; } }
    if(b<0) return;
    Page o=pages.get(b); pages.set(b,new Page(level,o));
  }
  private static Slot take(int lv){
    for(int i=0;i<pages.size();i++){ Page p=pages.get(i); if(p.level==lv){ Slot s=p.take(); if(s!=null) return s; } }
    if(pages.size()<maxPages){ Page p=new Page(lv,null); pages.add(p); return p.take(); }
    starved=true; return null;
  }

  /** Отложенно освобождаем слоты ушедших из кадра (>120 кадров); полностью пустые страницы освобождаем через 1200 кадров */
  private static void sweep(CrowdDrawer d){
    if(pages.isEmpty()) return; if(sweep>=pages.size()) sweep=0; Page p=pages.get(sweep);
    if(p.nfree<p.count) for(Slot s:p.slots) if(s.zombie!=null&&(fno-s.seen>120||s.zombie.horde$!=s.z||(s.z.r!=s&&!(s.z.r instanceof Slot o&&o.next==s&&o.nextGen==s.gen)))){ if(s.z.r==s) s.z.r=null; p.retire(s,fno); }
    if(!p.isFullyEmpty()) p.emptySince=fno; else if(fno-p.emptySince>1200){ pages.remove(sweep); CrowdDrawer.trash.add(p); return; }
    sweep++;
  }

  static final int THINBIT=Switch.bit("thin"); static final long THIN_NS=250_000_000L; static long nsLight, nsShadow, nsJob, nsSend; static int nTile;
  private static void tile(CrowdDrawer d,IsoZombie zb,Slot s){
    zb.checkUpdateModelTextures(); ModelManager.ModelSlot ms=zb.legsSprite.modelSlot; ModelInstance mi=ms.model; long t0=STAT>0?System.nanoTime():0;
    boolean old=(Switch.opt&THINBIT)!=0&&s.ready&&s.litBy==mi&&s.litGen==s.gen&&now-s.litAt<THIN_NS&&mi.playerData!=null&&mi.playerData[pi]!=null;
    if(!old){ mi.updateLights(); s.litAt=now; s.litBy=mi; s.litGen=s.gen; }
    ModelInstance.PlayerData pd=mi.playerData[pi]; long t1=STAT>0?System.nanoTime():0;
    float ar=Math.max(0.05f,pd.currentAmbient.x), ag=Math.max(0.05f,pd.currentAmbient.y), ab=Math.max(0.05f,pd.currentAmbient.z), l=0.02f;
    if(!cellBlack(zb.getCurrentSquare())) for(int i=0;i<3;i++){ ModelInstance.EffectLight e=pd.effectLightsMain[i]; if(e!=null&&e.radius>0) l+=Math.max(e.r,Math.max(e.g,e.b)); }
    // Умеренное усиление в темноте (макс 3x вместо 8x — убирает вспышки при наведении фонарика)
    float m=Math.max(ar,Math.max(ag,ab))*1.2f+l, k=m<0.5f?Math.min(3.0f,0.5f/m):1f;
    if(!old||s.z.hz>10){ ShadowParams q=zb.calculateShadowParams(sp); s.w=q.w; s.fm=q.fm; s.bm=q.bm; }
    s.drawn=fno; s.at=now; AnimationPlayer ap=zb.getAnimationPlayer(); s.ang=ap==null?0f:ap.getRenderedAngle(); s.dir=zb.getDir().ordinal(); zb.shadowFm=s.fm; zb.shadowBm=s.bm;
    long t2=STAT>0?System.nanoTime():0;
    d.job(ms,s,ar,ag,ab,k,l);
    if(STAT>0){ nTile++; nsLight+=t1-t0; nsShadow+=t2-t1; nsJob+=System.nanoTime()-t2; }
  }
  private static boolean cellBlack(IsoGridSquare sq){ return FBORenderCell.instance.isBlackedOutBuildingSquare(sq); }

  private static void quad(CrowdDrawer d,IsoZombie zb,Z z,Slot s,IsoGridSquare sq,float x,float y,float zz){
    nImp++; float a=zb.getAlpha(pi);
    if(shadows){ float h=zb.getHeightAboveFloor(); if(h<=0.5f){ float sa=zb.isSkeleton()?a*0.5f:a; if(h>0) sa*=1f-h/0.5f; if(sa>0.004f){ Vector2 av=zb.getAnimVector(v2); ColorInfo li=sq.lighting[pi].lightInfo();
      if(d.shTex==null||sq.getSlopedSurfaceDirection()!=null) FBORenderShadows.getInstance().addShadow(x,y,zz-h,fwd.set(av.x,av.y,0f),s.w,s.fm,s.bm,li.r,li.g,li.b,sa,false);
      else { sa*=(li.r+li.g+li.b)*0.22f; float f=(float)Math.sqrt(av.x*av.x+av.y*av.y), zs=zz-h; if(sa>0.004f&&f>1e-4f) d.shadow(x-camX,y-camY,zs,depth(x,y,zs)+(x+y<camX+camY?-1.4e-4f:-1.5e-4f),av.x/f,av.y/f,Math.max(s.w,0.65f),Math.max(s.fm,0.65f)*f,Math.max(s.bm,0.65f)*f,sa); } } } }
    if(a<0.01f) return;
    sq.interpolateLight(inf,x-sq.x,y-sq.y); float r=inf.r,g=inf.g,b=inf.b,f=1f;
    if(cellBlack(sq)){ f=1f-FBORenderCell.instance.getBlackedOutRoomFadeRatio(sq); r*=f; g*=f; b*=f; }
    float depth=depth(x+jx,y+jy,zz)-1.0E-4f;
    d.quad(s,x-camX,y-camY,zz,depth,r,g,b,a,f);
  }
}
