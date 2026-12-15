package pzhorde.render;
import java.nio.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import pzhorde.core.*;
import zombie.core.*;
import zombie.core.opengl.*;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.model.*;
import zombie.core.textures.*;
import zombie.core.sprite.SpriteRenderState;
import zombie.iso.*;

/** Одна пачка на кадр: сначала обновить картинки в атласе, затем нарисовать готовых импосторов одним вызовом на страницу.
 *  БЕЗ чужих спрайтов (foreign_lend == 0) и БЕЗ скрытий (hidden_quads == 0): сюда попадают только готовые слоты!
 *  Внутри страницы импосторы отсортированы по глубине (от дальних к ближним), порог альфы 0.5 убирает ореолы и z-fighting. */
final class CrowdDrawer extends TextureDraw.GenericDrawer {
  static final int F=12;
  static volatile long renderNs, tileNs, waitNs; static volatile int drops, rframes; static volatile float tileUs=45;
  static final boolean GLDBG=Integer.getInteger("horde.render.gl",0)>0; private static int glTick; static volatile boolean created; private static int foreign;
  private static void gl(String where){ int e=GL11.glGetError(); if(e==0) return; int n=0; while(n++<16&&GL11.glGetError()!=0); throw new IllegalStateException("OpenGL 0x"+Integer.toHexString(e)+" — "+where); }
  private static final ConcurrentLinkedQueue<CrowdDrawer> pool=new ConcurrentLinkedQueue<>();
  static CrowdDrawer alloc(){ CrowdDrawer d=pool.poll(); return d==null?new CrowdDrawer():d; }
  static void drop(CrowdDrawer d){ d.postRender(); }

  float[] q=new float[F*512]; Page[] qp=new Page[512]; Slot[] qs=new Slot[512]; int n;
  Job[] job=new Job[64]; int jobs; final ArrayList<Page> use=new ArrayList<>();
  static final ConcurrentLinkedQueue<Page> trash=new ConcurrentLinkedQueue<>();
  static void sweep(){ for(Page p;(p=trash.poll())!=null;){ p.gone=true; p.delete(); } }
  int[] off=new int[16], cnt=new int[16]; Page[] run=new Page[16]; int runs; ByteBuffer buf; float camX,camY;
  private long[] sortKey=new long[512];

  void quad(Slot s,float x,float y,float z,float depth,float r,float g,float b,float a,float f){
    if(n==qp.length){ int m=n*2; q=Arrays.copyOf(q,m*F); qp=Arrays.copyOf(qp,m); qs=Arrays.copyOf(qs,m); }
    int i=n*F; q[i]=x; q[i+1]=y; q[i+2]=z; q[i+3]=depth; q[i+4]=r; q[i+5]=g; q[i+6]=b; q[i+7]=a; q[i+8]=s.px; q[i+9]=s.py; q[i+10]=f; qp[n]=s.page; qs[n++]=s;
  }
  private boolean lit; Slot[] who=new Slot[512];
  static volatile int newMax=16; static final long CLOTH_NS=Integer.getInteger("horde.clothms",4)*1_000_000L, FIRST_NS=Integer.getInteger("horde.firstms",8)*1_000_000L;
  boolean first; private Job[] tmp=new Job[64];
  private void firsts(){ int a=0, b=0; if(tmp.length<jobs) tmp=new Job[job.length]; for(int i=0;i<jobs;i++){ Job j=job[i]; if(j.first) job[a++]=j; else tmp[b++]=j; } System.arraycopy(tmp,0,job,a,b); Arrays.fill(tmp,0,b,null); }
  float[] sh=new float[F*256]; int ns; Texture shTex;
  void shadow(float x,float y,float z,float depth,float fx,float fy,float w,float fm,float bm,float a){
    int i=ns++*F; if(i==sh.length) sh=Arrays.copyOf(sh,i*2); sh[i]=x; sh[i+1]=y; sh[i+2]=z; sh[i+3]=depth; sh[i+4]=fx; sh[i+5]=fy; sh[i+6]=w; sh[i+7]=fm; sh[i+8]=bm; sh[i+9]=a;
  }
  void job(ModelManager.ModelSlot ms,Slot s,float ar,float ag,float ab,float k,float l){
    if(jobs==job.length) job=Arrays.copyOf(job,jobs*2); Job j=job[jobs]; if(j==null) j=job[jobs]=new Job();
    ModelSlotRenderData sd=ModelSlotRenderData.alloc(); sd.initModel(ms); ms.renderRefCount++;
    j.sd=sd; j.ms=ms; j.slot=s; j.gen=s.gen; j.first=!s.ready; j.ar=ar; j.ag=ag; j.ab=ab; j.s=k; j.l=l; jobs++;
    if(Crowd.TIMED){ long t=System.nanoTime(); j.future=Lazy.go(j); Crowd.nsSend+=System.nanoTime()-t; } else j.future=Lazy.go(j);
  }

  /** Раскладка по страницам с сортировкой по глубине (от дальних к ближним) и передача в поток рендера */
  void submit(){
    if(n==0&&ns==0&&jobs==0&&trash.isEmpty()){ pool.add(this); return; }
    first=Crowd.first; if(first&&jobs>1) firsts();
    camX=IsoCamera.frameState.camCharacterX; camY=IsoCamera.frameState.camCharacterY; runs=0;
    for(int i=0;i<n;i++){ Page p=qp[i]; if(p.n++==0){ p.at=use.size(); use.add(p); } }
    if(use.size()>off.length){ int m=use.size()*2; off=new int[m]; cnt=new int[m]; run=new Page[m]; }
    int at=0;
    for(int i=0;i<use.size();i++){ Page p=use.get(i); run[runs]=p; off[runs]=at; cnt[runs++]=p.n; at+=p.n; p.n=0; }
    if(sortKey.length<n) sortKey=new long[Math.max(n,sortKey.length*2)];
    // Упаковываем (pageIdx << 48) | (~depthBits << 16) | i — сортировка по странице, внутри страницы от большей глубины (дальше) к меньшей (ближе)
    for(int i=0;i<n;i++){
      long pi=qp[i].at;
      int db=Float.floatToRawIntBits(Math.max(0f,q[i*F+3]));
      long invDepth=(~db)&0xFFFFFFFFL;
      sortKey[i]=(pi<<48)|(invDepth<<16)|i;
    }
    Arrays.sort(sortKey,0,n);
    int all=n+ns; if(buf==null||buf.capacity()<all*F*4) buf=BufferUtils.createByteBuffer(Math.max(1024,all*2)*F*4);
    FloatBuffer fb=buf.clear().asFloatBuffer(); lit=false; if(who.length<n) who=new Slot[qp.length];
    for(int p=0;p<n;p++){
      int idx=(int)(sortKey[p]&0xFFFF);
      who[p]=qs[idx];
      fb.put(p*F,q,idx*F,F);
    }
    fb.put(n*F,sh,0,ns*F); buf.limit(all*F*4);
    use.clear(); SpriteRenderer.instance.drawGeneric(this);
  }

  // ---------- поток рендера ----------
  private static final int FAULT=Integer.getInteger("horde.render.fault",0); private static int faultN;
  private static int prog, sprog, suT, suM0, suDx, suDy, suDz, vao, vbo, uM0, uDx, uDy, uDz, uSize, uTile, uView; static volatile boolean broken;
  private static final Matrix4f mvp=new Matrix4f(); private static final Vector4f c=new Vector4f(), e=new Vector4f(); private static final int[] vp=new int[4];

  @Override public void render(){
    long t0=System.nanoTime(); if(broken){ sweep(); return; }
    boolean chk=GLDBG||(++glTick&255)==0;
    if(chk) for(int i=0;i<16&&GL11.glGetError()!=0;i++) if(GLDBG&&foreign++<3) Log.i("render: ошибка OpenGL до нас (игра)");
    int fbo=GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING); GL11.glGetIntegerv(GL11.GL_VIEWPORT,vp);
    GL11.glPushClientAttrib(-1); GL11.glPushAttrib(1048575);
    try {
      sweep(); if(FAULT>0&&++faultN%FAULT==0) throw new IllegalStateException("проверка: сбой по заказу");
      if(jobs>0){ tiles(); if(chk||created){ created=false; gl("картинки"); } GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,fbo); GL11.glViewport(vp[0],vp[1],vp[2],vp[3]); }
      tileNs+=System.nanoTime()-t0;
      if(n>0&&!lit){ lit=true; light(); }
      if(n+ns>0) quads();
      if(chk) gl("пачка");
    } catch(Throwable t){ Crowd.fail("drawer",t); }
    finally {
      GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,fbo); GL30.glBindVertexArray(0); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);
      GL11.glPopAttrib(); GL11.glPopClientAttrib(); GL20.glUseProgram(0); ShaderHelper.forgetCurrentlyBound(); ShaderHelper.glUseProgramObjectARB(0);
      Texture.lastTextureID=-1; GL11.glEnable(GL11.GL_TEXTURE_2D); SpriteRenderer.ringBuffer.restoreVbos=true; SpriteRenderer.ringBuffer.restoreBoundTextures=true;
      GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glEnable(GL11.GL_BLEND); GL11.glEnable(GL11.GL_ALPHA_TEST); GL11.glAlphaFunc(GL11.GL_GREATER,0f); GLStateRenderThread.restore();
    }
    renderNs+=System.nanoTime()-t0; rframes++;
  }

  /** Текущий свет клетки → умеренный множитель к свету картинки (потолок 2.5x — без вспышек в темноте/при фонарике) */
  private void light(){
    FloatBuffer fb=buf.duplicate().order(buf.order()).clear().asFloatBuffer();
    for(int p=0;p<n;p++){
      Slot o=who[p]; who[p]=null;
      int a=p*F; float l=o.lr*fb.get(a+10);
      fb.put(a+4,Math.min(2.5f,(fb.get(a+4)+l)*o.mr));
      fb.put(a+5,Math.min(2.5f,(fb.get(a+5)+l)*o.mg));
      fb.put(a+6,Math.min(2.5f,(fb.get(a+6)+l)*o.mb));
    }
  }

  private void tiles() throws Exception {
    Page cur=null; int cloth=0, late=0; long t1=System.nanoTime(), w0=waitNs; boolean atlas=Atlas.on();
    if(atlas) Atlas.begin();
    for(int i=0;i<jobs;i++){
      Job j=job[i]; long ta=System.nanoTime(); j.await(); long tb=System.nanoTime(); waitNs+=tb-ta;
      ModelSlotRenderData sd=j.sd; Slot s=j.slot; Page p=s.page; if(p.gone||s.gen!=j.gen) continue;
      if(sd.textureCreator!=null){ if(cloth>0&&System.nanoTime()-t1-(waitNs-w0)>(first&&j.first?FIRST_NS:CLOTH_NS)){ if(!first||j.first) late++; j.skip(); continue; } cloth++; }
      sd.checkReady(); if(!sd.canRender()){ drops++; j.skip(); continue; }
      if(atlas) try{ if(Atlas.add(j)) continue; }catch(Throwable t){ Atlas.begin(); atlas=false; Atlas.fail(t); for(int k=0;k<i;k++){ Job q=job[k]; if(!q.slot.page.gone&&q.slot.gen==q.gen&&!q.sd.rendered&&q.sd.canRender()) one(q,true); } cur=null; }
      one(j,p!=cur); cur=p;
    }
    if(atlas) try{ Atlas.flush(); }catch(Throwable t){ Atlas.fail(t); }
    if(late>0) newMax=Math.max(4,Math.min(newMax,cloth)); else if(newMax<48) newMax+=2;
    float us=(System.nanoTime()-t1-(waitNs-w0))/1000f/jobs; tileUs+=(Math.min(us,tileUs*3)-tileUs)*0.05f;
  }

  /** одна картинка путём игры (с тем же premultiplied alpha blendFuncSeparate, что и Atlas) */
  private void one(Job j,boolean first) throws Exception {
    ModelSlotRenderData sd=j.sd; Slot s=j.slot; Page p=s.page; Core core=Core.getInstance();
    p.bind(); if(first){ GL11.glDisable(GL11.GL_STENCIL_TEST); GL11.glColorMask(true,true,true,true); GL11.glClearColor(0,0,0,0); GL11.glClearDepth(1); }
    GL11.glViewport(s.px,s.py,p.tw,p.th); GL11.glScissor(s.px,s.py,p.tw,p.th); GL11.glEnable(GL11.GL_SCISSOR_TEST); GL11.glDepthMask(true); GL11.glDepthRange(0,1); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
    GL11.glEnable(GL11.GL_BLEND); GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA);
    GL11.glEnable(GL11.GL_ALPHA_TEST); GL11.glEnable(GL11.GL_DEPTH_TEST);
    core.projectionMatrixStack.push(core.projectionMatrixStack.alloc().setOrtho(-Page.W/3840f,Page.W/3840f,-Page.DOWN/1920f,Page.UP/1920f,-10f,10f));
    core.modelViewMatrixStack.push(view(core.modelViewMatrixStack.alloc()).scale(-1.5f,1.5f,1.5f).rotate(sd.animPlayerAngle+(float)Math.PI,0,1,0).translate(0,-0.48f,0));
    GL11.glDepthRange(-10,10); sd.renderingToCard=true;
    try {
      float td=1f-(VertexBufferObject.getDepthValueAt(0,0,0)+1f)/2f; ModelInstanceRenderDataList l=sd.getModelData(); sd.modelSlot.model.targetDepth=td;
      for(int k=0;k<l.size();k++){ ModelInstanceRenderData m=l.get(k); if(m.modelInstance!=null) m.modelInstance.targetDepth=td; m.RenderCharacter(sd); }
      sd.rendered=sd.ready; j.done();
    } catch(Throwable t){ if(s.gen==j.gen) s.bad=true; Err.hit("render","картинка",t);
    } finally { sd.renderingToCard=false; GL11.glDepthRange(0,1); core.projectionMatrixStack.pop(); core.modelViewMatrixStack.pop(); }
  }
  private static Matrix4f view(Matrix4f m){ return m.scaling(Core.scale).rotate((float)(Math.PI/6),1,0,0).rotate((float)(Math.PI*3/4),0,1,0); }

  private void quads(){
    if(prog==0) program();
    Core core=Core.getInstance(); SpriteRenderState st=SpriteRenderer.instance.getRenderingState(); PlayerCamera cam=st.playerCamera[st.playerIndex];
    core.DoPushIsoStuff(camX,camY,0f,0f,false); core.projectionMatrixStack.peek().mul(core.modelViewMatrixStack.peek(),mvp); c.set(0,0.48f,0,1).mul(mvp); e.set(0,0,0,1).mul(mvp); float gx=e.x, gy=e.y; core.DoPopIsoStuff();
    float ow=cam.offscreenWidth/1920f, oh=cam.offscreenHeight/1920f;
    GL20.glUseProgram(prog); GL20.glUniform2f(uM0,c.x,c.y); view(mvp);
    e.set(-1,0,0,0).mul(mvp); GL20.glUniform2f(uDx,e.x*2/ow,e.y*2/oh); e.set(0,0,-1,0).mul(mvp); GL20.glUniform2f(uDy,e.x*2/ow,e.y*2/oh); e.set(0,2.44949f,0,0).mul(mvp); GL20.glUniform2f(uDz,e.x*2/ow,e.y*2/oh);
    GL20.glUniform4f(uSize,-(float)Page.W/cam.offscreenWidth,-2f*Page.DOWN/cam.offscreenHeight,2f*Page.W/cam.offscreenWidth,2f*Page.H/cam.offscreenHeight);
    GL20.glUniform2f(uView,vp[2],vp[3]);
    GL11.glEnable(GL11.GL_DEPTH_TEST); GL11.glDepthFunc(GL11.GL_LESS); GL11.glDepthMask(true); GL11.glDepthRange(0,1); GL11.glEnable(GL11.GL_BLEND); GL11.glBlendFunc(GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA);
    GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_SCISSOR_TEST); GL11.glColorMask(true,true,true,true);
    GL30.glBindVertexArray(vao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,vbo); GL15.glBufferData(GL15.GL_ARRAY_BUFFER,buf,GL15.GL_STREAM_DRAW);
    if(ns>0){
      GL20.glUseProgram(sprog); GL20.glUniform2f(suM0,gx,gy); e.set(-1,0,0,0).mul(mvp); GL20.glUniform2f(suDx,e.x*2/ow,e.y*2/oh); e.set(0,0,-1,0).mul(mvp); GL20.glUniform2f(suDy,e.x*2/ow,e.y*2/oh); e.set(0,2.44949f,0,0).mul(mvp); GL20.glUniform2f(suDz,e.x*2/ow,e.y*2/oh);
      GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glBindTexture(GL11.GL_TEXTURE_2D,shTex.getTextureId().getID()); GL11.glDepthMask(false); GL11.glDepthFunc(GL11.GL_LEQUAL);
      attribs(n); GL31.glDrawArraysInstanced(GL11.GL_TRIANGLE_STRIP,0,4,ns); GL11.glDepthMask(true); GL11.glDepthFunc(GL11.GL_LESS); GL20.glUseProgram(prog);
    }
    for(int i=0;i<runs;i++){ Page p=run[i]; if(p.fbo==0) continue;
      GL13.glActiveTexture(GL13.GL_TEXTURE1); GL11.glBindTexture(GL11.GL_TEXTURE_2D,p.depth); GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glBindTexture(GL11.GL_TEXTURE_2D,p.color);
      GL20.glUniform3f(uTile,p.tw,p.th,p.level==1?1:0);
      attribs(off[i]);
      GL31.glDrawArraysInstanced(GL11.GL_TRIANGLE_STRIP,0,4,cnt[i]);
    }
  }

  private static void attribs(int first){ for(int a=0;a<3;a++) GL20.glVertexAttribPointer(a,4,GL11.GL_FLOAT,false,F*4,(long)first*F*4+a*16); }

  private static final String SVS="""
    #version 130
    in vec4 aPos; in vec4 aCol; in vec4 aUv; uniform vec2 uM0,uDx,uDy,uDz; out vec2 uv; flat out float al; out float dep;
    void main(){
      vec2 k=vec2(float(gl_VertexID&1),float(gl_VertexID>>1));
      vec2 d=aCol.xy*mix(aCol.w,-aUv.x,k.y)+vec2(aCol.y,-aCol.x)*aCol.z*(k.x*2.0-1.0);
      gl_Position=vec4(uM0+uDx*(aPos.x+d.x)+uDy*(aPos.y+d.y)+uDz*aPos.z,0.0,1.0); dep=aPos.w-(d.x+d.y)*0.00144335; uv=k; al=aUv.y;
    }""";
  private static final String SFS="""
    #version 130
    uniform sampler2D tCol; in vec2 uv; flat in float al; in float dep; out vec4 frag;
    void main(){ float a=texture(tCol,uv).a*al; if(a<0.002) discard; gl_FragDepth=clamp(dep,0.0,1.0); frag=vec4(0.0,0.0,0.0,a); }""";
  private static final String VS="""
    #version 130
    in vec4 aPos; in vec4 aCol; in vec4 aUv;
    uniform vec2 uM0,uDx,uDy,uDz,uView; uniform vec4 uSize; uniform vec3 uTile;
    out vec2 uv; flat out vec4 box; flat out vec4 col; flat out float dep;
    void main(){
      vec2 k=vec2(float(gl_VertexID&1),float(gl_VertexID>>1));
      vec2 o=uM0+uDx*aPos.x+uDy*aPos.y+uDz*aPos.z+uSize.xy;
      if(uTile.z>0.5) o=floor((o*0.5+0.5)*uView+0.5)/uView*2.0-1.0;
      gl_Position=vec4(o+uSize.zw*k,0.0,1.0);
      uv=(aUv.xy+uTile.xy*k)/2048.0; box=vec4(aUv.xy+0.5,aUv.xy+uTile.xy-0.5)/2048.0; col=aCol; dep=aPos.w;
    }""";
  // Жёсткий порог t.a < 0.50 при записи gl_FragDepth + GL_NEAREST на цвете и глубине = ноль ореолов и z-fighting
  private static final String FS="""
    #version 130
    uniform sampler2D tCol,tDep; in vec2 uv; flat in vec4 box; flat in vec4 col; flat in float dep; out vec4 frag;
    void main(){
      vec2 p=clamp(uv,box.xy,box.zw); float d=texture(tDep,p).r; if(d>=0.99999) discard;
      vec4 t=texture(tCol,p); if(t.a<0.50) discard;
      gl_FragDepth=clamp(d-0.5+dep,0.0,1.0);
      vec3 rgb=min(t.rgb*col.rgb,vec3(t.a));
      frag=vec4(rgb*col.a,t.a*col.a);
    }""";

  private static int shader(int type,String src){ int s=GL20.glCreateShader(type); GL20.glShaderSource(s,src); GL20.glCompileShader(s); if(GL20.glGetShaderi(s,GL20.GL_COMPILE_STATUS)==0) throw new IllegalStateException("шейдер: "+GL20.glGetShaderInfoLog(s)); return s; }
  private static int link(String vs,String fs){ int v=shader(GL20.GL_VERTEX_SHADER,vs), f=shader(GL20.GL_FRAGMENT_SHADER,fs), p=GL20.glCreateProgram(); GL20.glAttachShader(p,v); GL20.glAttachShader(p,f);
    GL20.glBindAttribLocation(p,0,"aPos"); GL20.glBindAttribLocation(p,1,"aCol"); GL20.glBindAttribLocation(p,2,"aUv"); GL30.glBindFragDataLocation(p,0,"frag"); GL20.glLinkProgram(p);
    if(GL20.glGetProgrami(p,GL20.GL_LINK_STATUS)==0) throw new IllegalStateException("программа: "+GL20.glGetProgramInfoLog(p)); GL20.glDeleteShader(v); GL20.glDeleteShader(f); return p; }
  private static void program(){
    try { int p=link(VS,FS); sprog=link(SVS,SFS); suM0=GL20.glGetUniformLocation(sprog,"uM0"); suDx=GL20.glGetUniformLocation(sprog,"uDx"); suDy=GL20.glGetUniformLocation(sprog,"uDy"); suDz=GL20.glGetUniformLocation(sprog,"uDz"); GL20.glUseProgram(sprog); GL20.glUniform1i(GL20.glGetUniformLocation(sprog,"tCol"),0);
      uM0=GL20.glGetUniformLocation(p,"uM0"); uDx=GL20.glGetUniformLocation(p,"uDx"); uDy=GL20.glGetUniformLocation(p,"uDy"); uDz=GL20.glGetUniformLocation(p,"uDz"); uSize=GL20.glGetUniformLocation(p,"uSize"); uTile=GL20.glGetUniformLocation(p,"uTile"); uView=GL20.glGetUniformLocation(p,"uView");
      GL20.glUseProgram(p); GL20.glUniform1i(GL20.glGetUniformLocation(p,"tCol"),0); GL20.glUniform1i(GL20.glGetUniformLocation(p,"tDep"),1);
      vao=GL30.glGenVertexArrays(); vbo=GL15.glGenBuffers(); GL30.glBindVertexArray(vao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,vbo); for(int a=0;a<3;a++){ GL20.glEnableVertexAttribArray(a); GL33.glVertexAttribDivisor(a,1); }
      GL30.glBindVertexArray(0); prog=p; Log.i("render: пачка готова, "+GL11.glGetString(GL11.GL_RENDERER));
    } catch(RuntimeException x){ broken=true; throw x; }
  }

  @Override public void postRender(){
    for(int i=0;i<jobs;i++){ Job j=job[i]; try { j.await(); } catch(Throwable t){ Err.hit("render","init",t); }
      try { j.sd.postRender(); } catch(Throwable t){ Err.hit("render","postRender",t); } j.sd=null; j.ms=null; j.slot=null; }
    for(int i=0;i<n;i++){ qp[i]=null; qs[i]=null; } for(int i=0;i<runs;i++) run[i]=null;
    n=ns=jobs=runs=0; shTex=null; use.clear(); pool.add(this);
  }
}
