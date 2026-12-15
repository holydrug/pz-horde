package pzhorde.perf;
import pzhorde.core.*;
/** Тормоза от модов: пустые вызовы OnZombieUpdate/OnCharacterCollide и частота перерисовки интерфейса. */
public final class PerfModule implements pzhorde.core.Module {
  public String name(){ return "perf"; }
  public void patch(Patches p){
    p.replace("zombie/Lua/Event","trigger",null,"pzhorde/perf/Events","trigger");
    String C="zombie/core/Core",U="pzhorde/perf/Ui";
    p.call(C,"StartFrameUI",null,C,"getOptionUIRenderFPS",U,"fps");
    p.call(C,"EndFrameUI",null,C,"getOptionUIRenderFPS",U,"fps");
    p.ret(C,"StartFrameUI",null,U,"begin");
    p.head(C,"EndFrameUI",null,U,"end");
    p.head("zombie/ui/UIManager","render","()V","pzhorde/perf/Panels","start");
    p.call("zombie/ui/UIManager","render","()V","zombie/ui/UIElementInterface","render","pzhorde/perf/Panels","element");
    p.replace("zombie/vehicles/BaseVehicle","updateAnimationPlayer",null,"pzhorde/perf/Cars","update");
    p.replace("zombie/iso/weather/fx/WeatherFxMask","drawFxMask",null,"pzhorde/perf/Mask","draw");
    p.call("zombie/iso/IsoChunk","addBloodSplat",null,"zombie/iso/IsoChunk","invalidateRenderChunkLevel","pzhorde/perf/Blood","dirty");
    p.call("zombie/iso/fboRenderChunk/FBORenderCell","renderOneLevel_Blood","(Lzombie/iso/IsoChunk;IIIII)V","zombie/iso/sprite/IsoSprite","renderBloodSplat","pzhorde/perf/Blood","splat");
    p.guard("zombie/iso/fboRenderChunk/FBORenderCell","renderOneLevel_Blood","(Lzombie/iso/IsoChunk;IIIII)V","pzhorde/perf/Pack","chunk");
    String Q="zombie/iso/objects/IsoMannequin",A="zombie/core/skinnedmodel/advancedanimation/AnimatedModel";
    p.call(Q,"render",null,A,"setModelData","pzhorde/perf/Dolls","set");
    p.head(Q,"syncModel",null,"pzhorde/perf/Dolls","sync");
    p.head("zombie/core/textures/TextureIDAssetManager","startLoading",null,"pzhorde/perf/Early","ask");
    p.ret("zombie/asset/FileTask_LoadImageData","call",null,"pzhorde/perf/Early","mips");
    p.ret("zombie/iso/IsoWorld","init",null,"pzhorde/perf/Early","beasts");
    p.raw("se/krka/kahlua/j2se/KahluaTableImpl",Tab.patch());
  }
}
