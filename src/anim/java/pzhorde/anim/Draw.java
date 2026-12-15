package pzhorde.anim;
import org.lwjgl.opengl.*;
import pzhorde.core.*;
import zombie.characters.IsoZombie;
import zombie.core.*;
import zombie.core.opengl.GLStateRenderThread;
import zombie.core.skinnedmodel.model.*;
import zombie.core.skinnedmodel.shader.Shader;
import zombie.core.textures.Texture;
import zombie.debug.DebugOptions;
/** Поток рендера: зомби настоящей моделью. Вид тот же, но без сохранения всего состояния GL на каждого, свет и палитра — один раз на шейдер, а не на каждую вещь одежды. */
public final class Draw {
  public static long drawn, parts, palettes, stateBad; private static int tick;
  public static void character(Object o){ ModelSlotRenderData d=(ModelSlotRenderData)o; if(!Switch.anim||Core.debug||!(d.character instanceof IsoZombie)||d.debugChunkState||!safe(d)){ d.performRenderCharacter$orig(); return; }
    int[] was=Bones.CHECK&&(tick++&63)==0?state():null;
    try{ draw(d); } catch(Throwable t){ Err.hit("anim","модель",t); } finally{ restore(); }
    if(was!=null) compare(was,state()); }
  private static boolean safe(ModelSlotRenderData d){ try{ return can(d); }catch(Throwable t){ Err.off(t,"anim","performRenderCharacter"); return false; } }
  private static boolean can(ModelSlotRenderData d){ DebugOptions g=DebugOptions.instance; if(g.fboRenderChunk.nolighting.getValue()||g.isoSprite.characterMipmapColors.getValue()||g.character.debug.render.skipCharacters.getValue()||g.debugDrawSkipDrawNonSkinnedModel.getValue()) return false;
    var l=d.ready?d.modelData:d.readyModelData; for(int i=0,n=l.size();i<n;i++){ Shader e=l.get(i).model.effect; if(e==null||e.isInstanced()||e.getID()==0) return false; } return true; }
  private static void draw(ModelSlotRenderData d){
    GL11.glEnable(3042); GL11.glBlendFunc(770,771); GL11.glEnable(3008); GL11.glAlphaFunc(516,0.01F); GL11.glEnable(2929); GL11.glDisable(3089); GLStateRenderThread.DepthMask.restore();
    var l=d.ready?d.modelData:d.readyModelData; Model.CharacterModelCameraBegin(d); GL11.glDepthFunc(513);
    try{ float dv=VertexBufferObject.getDepthValueAt(0,0,0), td=d.squareDepth-(dv+1.0F)/2.0F+0.5F-1.0E-4F; d.modelSlot.model.targetDepth=td;
      if(d.alpha<0.01F||d.animPlayer==null) return; drawn++;
      Shader cur=null; int cull=-2, pal=-1, light=-1; Object player=null; boolean second=false;
      for(int i=0,n=l.size();i<n;i++){ ModelInstanceRenderData p=l.get(i); ModelInstance m=p.modelInstance; m.targetDepth=td; p.tintR=m.tintR; p.tintG=m.tintG; p.tintB=m.tintB; p.tex=m.tex; Texture tex=p.tex!=null?p.tex:m.model.tex; if(tex==null) continue;
        if(i>0&&!second){ second=true; GLStateRenderThread.Blend.restore(); GLStateRenderThread.DepthMask.restore(); GLStateRenderThread.ScissorTest.restore(); } // как в игре: со второй части — её текущее состояние
        int c=m.modelScript==null||m.modelScript.cullFace==-1?1028:m.modelScript.cullFace; if(c!=cull){ if(c==0) GL11.glDisable(2884); else { if(cull<=0) GL11.glEnable(2884); GL11.glCullFace(c); } cull=c; }
        Shader e=p.model.effect; if(e!=cur){ e.Start(); cur=e; pal=-1; light=-1; }
        if(e.isStatic) e.setTransformMatrix(p.xfrm,true);
        else { Clips.Skin k=p.matrixPaletteValid?Clips.known(m.model.tag):null; int id=k!=null&&k.ok?k.id:-1; if(id<0||id!=pal||player!=m.animPlayer){ e.setMatrixPalette(p.matrixPalette); palettes++; pal=id; player=m.animPlayer; } }
        int lt=p.ignoreLighting?1:0; if(light<0){ e.setLights(d,5); e.setLightingAmount(1.0F); e.setAlpha(d.alpha); e.setScale(d.finalScale); }
        if(light!=lt){ light=lt; if(lt==1) e.setAmbient(1,1,1); else e.setAmbient(d.ambientR*0.45F,d.ambientG*0.45F,d.ambientB*0.45F); }
        e.setTexture(p.tex!=null?p.tex:p.model.tex,"Texture",0); e.setTargetDepth(m.parent!=null?m.parent.targetDepth:m.targetDepth); e.setDepthBias(p.depthBias/50.0F); e.setHueShift(p.hue); e.setTint(p.tintR,p.tintG,p.tintB);
        p.model.mesh.Draw(e); parts++; if(d.finalScale!=1) { e.setScale(1.0F); light=-1; } }
      if(cur!=null) cur.End();
    } finally{ Model.CharacterModelCameraEnd(); } }
  /** то, что в игре делал glPopAttrib: наши изменения назад, остальное — её же учётом состояния */
  private static void restore(){ GL11.glDisable(2884); GL11.glCullFace(1029); for(int i=0;i<5;i++) GL20.glEnableVertexAttribArray(i); GL20.glDisableVertexAttribArray(5); GL13.glActiveTexture(33984);
    Texture.lastTextureID=-1; GL11.glEnable(3553); SpriteRenderer.ringBuffer.restoreVbos=true; GL11.glDisable(2929); GL11.glEnable(3042); GL11.glEnable(3008); GL11.glAlphaFunc(516,0.0F); GLStateRenderThread.restore(); }
  // ---- сверка состояния GL до и после (только -Dhorde.anim.check=1) ----
  private static final int[] BIT={2884,3089,2960,2977,32823,2896,2912,3024,3058}; static int shown;
  private static int[] state(){ int[] s=new int[40]; int k=0; for(int b:BIT) s[k++]=GL11.glIsEnabled(b)?1:0; s[k++]=GL11.glGetInteger(2885); s[k++]=GL11.glGetInteger(34016); s[k++]=GL11.glGetInteger(2930); s[k++]=GL11.glGetInteger(32873+0)*0; s[k++]=GL11.glGetInteger(35725); s[k++]=GL11.glGetInteger(2886);
    float[] r=new float[2]; GL11.glGetFloatv(2928,r); s[k++]=(int)(r[0]*1000); s[k++]=(int)(r[1]*1000); for(int i=0;i<9;i++) s[k++]=GL20.glGetVertexAttribi(i,34338); return s; }
  private static void compare(int[] a,int[] b){ if(!java.util.Arrays.equals(a,b)){ stateBad++; if(shown++<5) Log.i("сверка GL: было "+java.util.Arrays.toString(a)+" стало "+java.util.Arrays.toString(b)); } }
}
