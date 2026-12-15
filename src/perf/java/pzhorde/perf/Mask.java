package pzhorde.perf;
import pzhorde.core.*;
import zombie.IndieGL;
import zombie.characters.IsoPlayer;
import zombie.iso.*;
import zombie.iso.weather.fx.WeatherFxMask;
/** Маска погоды внутри здания хранится в своей текстуре. Пока камера, клетка героя и набор клеток маски те же, она перерисовывается раз в KEEP мс, а не каждый кадр. */
public final class Mask {
  static final long KEEP=66_000_000L; static long at; static int ep=-1,w,h,n; static float ox,oy,zoom,cz; static Object sq,fbo; static int drawn,kept;
  static { World.onExit("perf",()->{ at=0; sq=null; fbo=null; }); }
  public static void draw(int p){
    if(!Opt.on(Opt.MASK)||p!=0||IsoPlayer.numPlayers>1){ at=0; WeatherFxMask.drawFxMask$orig(p); return; }
    var f=IsoCamera.frameState; long t=System.nanoTime(); var m=WeatherFxMask.playerMasks[p];
    if(at!=0&&t-at<KEEP&&ep==Switch.epoch&&f.offX==ox&&f.offY==oy&&f.zoom==zoom&&f.camCharacterZ==cz&&f.offscreenWidth==w&&f.offscreenHeight==h&&m.plrSquare==sq&&m.maskPointer==n&&WeatherFxMask.fboMask==fbo){ kept++;
      IndieGL.glDepthMask(false); IndieGL.disableDepthTest(); IndieGL.enableAlphaTest(); IndieGL.glAlphaFunc(516,.02f); IndieGL.glBlendFunc(770,771); return; }
    WeatherFxMask.drawFxMask$orig(p); drawn++; at=t; ep=Switch.epoch; ox=f.offX; oy=f.offY; zoom=f.zoom; cz=f.camCharacterZ; w=f.offscreenWidth; h=f.offscreenHeight; sq=m.plrSquare; n=m.maskPointer; fbo=WeatherFxMask.fboMask; }
}
