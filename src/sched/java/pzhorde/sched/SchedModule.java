package pzhorde.sched;
import pzhorde.core.*;
public final class SchedModule implements pzhorde.core.Module {
  static final String H="pzhorde/sched/Sched",S="zombie/MovingObjectUpdateScheduler",B="zombie/MovingObjectUpdateSchedulerUpdateBucket";
  public String name(){ return "sched"; }
  public void patch(Patches p){
    p.head(S,"startFrame",null,H,"start");
    p.replace(S,"getUpdateSchedulerSimulationLevelForObject",null,H,"level");
    p.head(S,"removeObject",null,H,"removed");
    p.guard(B,"add",null,H,"add");
    p.head(B,"update",null,H,"update");
    p.head(B,"postupdate",null,H,"postupdate");
    p.replace("zombie/iso/IsoWorld","sceneCullZombies",null,H,"cull");
    p.call("zombie/iso/IsoMovingObject","separate",null,null,"getECSComponent","pzhorde/sched/Fast","ecs");
    p.replace("zombie/iso/IsoMovingObject","separate",null,H,"separate");
    p.replace("zombie/characters/IsoPlayer","updateLOS",null,H,"los");
    p.guard("zombie/iso/IsoPhysicsObject","postupdate",null,H,"gib");
    if(Diag.ON){ p.head("zombie/iso/IsoObject","setTargetAlpha","(IF)V","pzhorde/sched/Why","target"); p.head("zombie/iso/IsoObject","setAlpha","(IF)V","pzhorde/sched/Why","alpha"); String D="pzhorde/sched/Diag"; p.ret("zombie/characters/BodyDamage/BodyDamage","AddRandomDamageFromZombie",null,D,"bite"); for(String k:new String[]{"IsoDoor","IsoThumpable","IsoWindow"}) p.head("zombie/iso/objects/"+k,"Thump","(Lzombie/iso/IsoMovingObject;I)V",D,"thump"); }
    p.replace("zombie/characters/IsoPlayer","TestZombieSpotPlayer",null,H,"spot");
    p.guard("zombie/characters/IsoZombie","updateVocalProperties",null,H,"vocals");
    String F="pzhorde/sched/Fast",C="zombie/characters/IsoGameCharacter",Z="zombie/characters/IsoZombie";
    p.replace(C,"getStateMachineComponent",null,F,"sm"); p.replace(C,"isRemote",null,F,"remote"); p.replace(C,"isLocal",null,F,"local");
    p.replace(Z,"getOwner",null,F,"owner"); p.replace(Z,"getNetworkCharacterAI","()Lzombie/characters/NetworkZombieAI;",F,"ai"); p.replace(Z,"isVehicleBetween",null,F,"vehicle");
    p.replace("zombie/ai/StateMachine","getMinimumSimulationLevel",null,F,"minSimLevel");
    p.replace(Z,"isSolidForSeparate",null,F,"solidForSeparate");
    p.head("zombie/iso/fboRenderChunk/FBORenderCell","renderInternal",null,H,"renderBegin");
    p.ret("zombie/iso/fboRenderChunk/FBORenderCell","renderInternal",null,H,"renderEnd");
  }
}
