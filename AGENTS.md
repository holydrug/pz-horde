# pz-horde — Architecture & Engineering Guide for Coding Agents

This file is the canonical technical reference for AI coding agents (Claude Code, Codex, Gemini/Antigravity, etc.) working on `pz-horde`. For the full task workflow, failure modes, and E2E verification protocol, also read [`.agents/skills/pz-horde-dev/SKILL.md`](.agents/skills/pz-horde-dev/SKILL.md).

## 1. What this repository is

`pz-horde` is a client-side `-javaagent` bytecode patch for **Project Zomboid Build 42.23** (Java 25+). It speeds up large zombie hordes (300–1000+), modded Lua/UI overhead, and removes vanilla's >510 black-silhouette model cap.

Hard rules:
- **Zero game files in repo or release jars.** `installer/pack.sh` rejects any jar containing classes outside `pzhorde/`, `horde/`, or `META-INF/`.
- **Build-pinned safety.** `Tool.java` writes SHA-256 bytecode hashes into `horde/hash`. At startup, `Agent` verifies target classes and refuses to patch mismatched game builds so PZ updates never crash a user's install.
- **No unverified claims.** Never claim an optimization helps, has no flicker, or is MP-safe without end-to-end evidence (see Section 5 and the skill).

## 2. Module map & bytecode pipeline

`build.sh` compiles `src/core/tool/Tool.java` + core bootstrap classes (`Patcher, Patches, Module, Agent, Log, Switch, Err, Flag`) **without** `pz-open.jar`, runs `Tool stub` to generate `build/stub/pz-open.jar` (publicized PZ bytecode for compilation), compiles selected modules, and runs `Tool finish` to validate hooks and emit `horde/hash`, `horde/modules`, `horde/version`.

| Module | Directory | Responsibility |
|---|---|---|
| `core` | `src/core/` | `-javaagent` bootstrap (`Agent`, `Patcher`, `Patches`), feature flags (`Switch`, `Flag`, `HotToggle` `Left Ctrl+Shift+F9`), world cleanup (`World.onExit`), 3-errors/min circuit breaker (`Err`), telemetry (`Metrics` using `GL33.GL_TIMESTAMP`, `Watch` 10 s `TELEM`). |
| `sched` | `src/sched/` | Negative-feedback zombie scheduler (`Sched`, `Tune`), smooth render-only position interpolation, LOS/spot/cull/separation throttling, and zero-alloc vanilla-equivalent fast paths (`Fast`: `minSimLevel`, `solidForSeparate`, `ecs`, `remote/local/owner/ai`). |
| `anim` | `src/anim/` | Off-thread parallel bone/skinning cache (`Bones`, `Act`, `Pool`, `Draw`). |
| `render` | `src/render/` | Distant zombie impostor atlas (`Crowd`, `CrowdDrawer`, `Atlas`, `Page`, `Slot`, `Job`, `Lazy`). Included in `Full`, omitted in `Safe`. |
| `perf` | `src/perf/` | Static HUD panel caching (`Panels`), no-op per-frame Lua event filtering (`Events`, `Filter`, `Known`), blood decal batching (`Blood`, `Pack`). |

### Critical build & bytecode gotchas
1. **`Flag.java` must never import `zombie.*`**: `build.sh` compiles it before `pz-open.jar` exists. Put PZ-API runtime toggle/UI code in `HotToggle.java` or `CoreHooks.java`.
2. **Hook ordering in `Module` classes**: When instrumenting a method with both `p.call(...)` and `p.replace(...)`, register `p.call` **before** `p.replace` (`p.replace` renames the original method to `<name>$orig`).
3. **Always hook `SpriteRenderer.postRender` on `p.ret`**, not `head`, when closing RenderThread/GPU timing brackets.
4. **Java static init order**: Static fields used inside `World.onExit(...)` lambdas declared in a `static { ... }` block must be declared *above* that `static` block.

## 3. Non-negotiable architectural invariants

### A. Zero-flicker invariants (`render` + `sched`)
- **No foreign sprite lending (`foreign_lend == 0`)**, **no hidden unbaked quads (`hidden_quads == 0`)**, **no eviction of occupied atlas pages (`atlas_evict == 0`)**. Until a zombie's *own* slot has `s.ready && !s.bad`, render its honest native 3D `model()`.
- **MainThread ↔ RenderThread slot lifetime**: `Page.retire(s, fno)` increments `volatile s.gen++` and holds the slot in a **5-frame** retirement ring (`RETIRE_FRAMES = 5`, strictly > PZ's 2–3 frame `SpriteRenderState` pipeline) before `drainRetired(fno)` returns it to `free[]`. `Job.done()` MUST check `if (q.gen != gen) return;` **before** writing `lr/mr/mg/mb` or `q.ready = true`.
- **Single `Z.draw` contract**: When `Switch.sched` is ON, `Crowd` obeys `Sched.scan()`'s `Z.draw` decision (with hysteresis). Never recompute competing model/impostor boundaries in `render`.
- **Zoom-jump immunity**: On a zoom change, `z.getScreenProperX/Y` is still in the *previous* zoom's offscreen coordinates during `Sched.scan()`. `Sched` keeps `zoomHold = 4` (wide screen window) and a 90-frame cull grace period (`s.visAt`) in `Sched.models()`; `Crowd.one()` also guards `draw == Z.NONE` and `!zb.hasActiveModel()` when the zombie already has a valid `ownReady` slot (and is not burning/prone/ragdoll/fake-dead).
- **Alpha & lighting**: Premultiplied alpha (`glBlendFuncSeparate(SRC_ALPHA, ONE_MINUS_SRC_ALPHA, ONE, ONE_MINUS_SRC_ALPHA)`), `GL_NEAREST`, alpha discard `0.50`, back-to-front per-page depth sort, darkness gain clamped (`3.0x`) to avoid flashlight pop.

### B. Negative feedback only (never build an FPS death spiral)
- As `frameMs` increases under load, zombie update periods MUST **increase** (`Tune.load` rises `1.0 → 3.5`, `posePeriod()` anchored to nominal `60f / effHz`, never `1000 / (hz * frameMs)`), and impostor rebake `Crowd.budget` MUST **decrease**.
- `Sched.scan()`'s `soft` per-frame budget must not be bypassable by `pose`; anti-starvation cap applies only after `max(p * 3, 24)` frames.

### C. OpenGL & thread isolation
- All custom GL passes (`CrowdDrawer.render`, `Atlas`, `Draw`) must save/restore FBO, viewport, attributes (`glPushAttrib` / `glPushClientAttrib`), unbind VAO/program/texture units, and call `GLStateRenderThread.restore()` (including `DepthMask` on `i == 0` in `Draw.java`).
- Patch GPU timing (`Metrics.java`) MUST use `GL33.GL_TIMESTAMP` query pairs (`glQueryCounter`), never `GL_TIME_ELAPSED` (which collides with external profiling tools).

### D. Multiplayer & UI correctness
- Smoothed coordinates (`d.sx/sy/sz`) are swapped onto `IsoZombie` **only** inside `FBORenderCell.renderInternal()` and restored in `renderEnd()` (and defensively in `Sched.start()`). Hitboxes, combat, and network sync always read real `z.x/y/z`.
- Close (`rank < near`), attacking, burning, grappled, highlighted, and vehicle-colliding zombies stay at `period = 1` and native 3D `Z.MODEL`.
- `Panels.java` must never break interactive UI: world movement/aiming keys (`WASD/LShift/Space/LCtrl/LAlt/RMB` outside panels) do not invalidate HUD cache, while hover, `LMB/MMB/wheel`, typing, timed actions, modals, and context menus force immediate live redraw.
- `HotToggle` (`Left Ctrl+Shift+F9`) only fires in `IngameState` and outside active text entry (`Core.currentTextEntryBox`).

## 4. Build & packaging commands

```bash
export PZ_JAR="/path/to/ProjectZomboid/projectzomboid.jar"
./build.sh full sched,render,anim,perf
./build.sh safe sched,anim,perf
./installer/pack.sh build/full/pz-horde.jar
./installer/pack.sh build/safe/pz-horde.jar
```

## 5. End-to-end verification & honesty rules

Before claiming any change works or shipping a build, follow `.agents/skills/pz-horde-dev/SKILL.md`:
1. **Profile first** (JFR + `TELEM` `Main/RThr/GPU/GC`), never guess bottlenecks.
2. **Paired symmetric A/B** (`A-B-B-A`) with **active player input** (`WASD+RMB`), tested at both `zoom=1.25` and `zoom=1.75`.
3. **Never misread capped FPS or GPU clock throttling**: report `Main ms`, `RThr ms`, `p99 (1% low)`, `max hitch`, true 3D GPU utilization + GPU clocks, and both `z` and `vis` counts.
4. **Visually inspect real PNGs + automated `A→B→A` flicker scans** — never declare "no flicker" from code review alone.
5. **Re-verify the exact final packaged `.zip`** after the last line of code changes; never ship an untested rebuild.
