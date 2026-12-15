package pzhorde.anim;
import pzhorde.core.*;
public class AnimModule implements pzhorde.core.Module {
  public String name(){ return "anim"; }
  public void patch(Patches p){
    String ap="zombie/core/skinnedmodel/animation/AnimationPlayer", at="zombie/core/skinnedmodel/animation/AnimationTrack", b="pzhorde/anim/Bones", f="pzhorde/anim/Prep";
    p.replace(ap,"updateAnimation_StandardAnimation",null,b,"standard");
    p.guard(ap,"updateMultiTrackBoneTransforms_DeferredMovementOnly",null,b,"deferredOnly");
    p.guard(at,"updatePose",null,b,"skipPose");
    p.head(at,"get",null,b,"trackGet");
    for(String m:new String[]{"getModelTransformAt","getTwistBoneAt","getBone","GetPropBoneMatrix"}) p.head(ap,m,null,b,"ensureI");
    p.head(ap,"getBoneTransformAt","(I)Lzombie/core/skinnedmodel/animation/AnimatorsBoneTransform;",b,"ensureI");
    p.head(ap,"getBoneTransformAt","(ILzombie/core/skinnedmodel/animation/BoneTransform;)Lzombie/core/skinnedmodel/animation/BoneTransform;",b,"ensureIO");
    p.head(ap,"getBoneTransform",null,b,"ensureIO"); p.head(ap,"getBoneModelTransform",null,b,"ensureIO");
    p.head(ap,"getSkinTransforms",null,b,"ensureO"); p.head(ap,"setIsoGameCharacter",null,b,"ensureO");
    p.head(ap,"transformRootChildBones",null,b,"game2"); p.head(ap,"updateRagdollInternal",null,b,"gameF"); p.head(ap,"updateAnimation_SharedSkeleTrack",null,b,"game3");
    p.head(ap,"updateMultiTrackBoneTransforms",null,b,"gameF"); p.head(ap,"copyBoneTransformsFromParentPlayer",null,b,"parent");
    p.head(ap,"resetBoneModelTransforms",null,b,"drop"); p.head(ap,"onReleased",null,b,"drop");
    Act.patch(p); Prep.patch(p);
    p.replace(Prep.SR,"performRenderCharacter",null,"pzhorde/anim/Draw","character");
  }
}
