package pzhorde.render;
import pzhorde.core.*;
/** Отрисовка толпы: дальние зомби — картинки из атласа одной пачкой, ближние — настоящая модель игры. */
public final class RenderModule implements pzhorde.core.Module {
  public String name(){ return "render"; }
  public void patch(Patches p){
    p.guard("zombie/iso/fboRenderChunk/FBORenderCell","renderMovingObjects","()V","pzhorde/render/Crowd","renderMovingObjects");
    p.replace("zombie/core/textures/TextureDraw","drawModel",null,"pzhorde/render/Lazy","draw");
    p.guard("zombie/iso/fboRenderChunk/FBORenderShadows","addShadow","(FFFLorg/joml/Vector3f;FFFFFFFZ)V","pzhorde/render/Crowd","addShadow");
  }
}
