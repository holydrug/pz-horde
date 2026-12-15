---
name: pz-horde-dev
description: Architecture, development workflow, invariants, and end-to-end honest verification protocol for the pz-horde Java performance patch (Project Zomboid Build 42.23). Use whenever designing, adding, debugging, profiling, benchmarking, or releasing changes to pz-horde so modifications stay flicker-free, MP-safe, and verified against real user scenarios with honest numbers.
---

# pz-horde Development & End-to-End Verification Skill

Use this skill for any non-trivial change to `pz-horde`: adding an optimization for a user-reported scenario (storage lag, horde combat, modded Lua spikes, zoom stutter, GPU load), fixing a visual/MP bug, updating to a new PZ build, or cutting a release.

Read [`AGENTS.md`](../../../AGENTS.md) first for the module map, build commands, and low-level bytecode gotchas.

---

## 1. Core Engineering Philosophy

1. **User scenarios beat synthetic microbenchmarks.** Optimize what real players actually suffer from: 300–1000+ zombie hordes with active `WASD+RMB` aiming/combat, night + fog + flashlight, rapid zoom cycling (`0.5 ↔ 1.75`), heavy modpacks (100+ mods), and base storage with many open containers.
2. **Evidence beats intuition.** Every change starts with a real profile (`TELEM`, JFR, LuaProf, or GL/flicker capture) and ends with paired A/B proof on the exact final binary.
3. **Flicker and desync are hard blockers, not minor polish.** A +20% FPS gain that flashes silhouettes on zoom or breaks MP zombie sync is a regression and must be reverted or fixed before proceeding.
4. **Tell the unvarnished truth.** Report every bottleneck, FPS cap ceiling, GPU clock-throttling artifact, and scenario where the patch does *not* help.

---

## 2. Step-by-Step Workflow for New Features / Fixes

### Phase 1 — Reproduce & Measure the User Scenario First
Before writing a single line of Java:
1. Define the exact target scenario (zombie count `z` & visible `vis`, zoom level, active input, weather/lighting, open UI panels, modpack, target CPU/GPU class).
2. Capture a baseline (`OFF`) with:
   - Built-in `TELEM` lines (`Zomboid/pz-horde.log`: `FPS`, `frame`, `max`, `slow100`, `Main`, `RThr`, `GPU`, `GC`, `z`, `vis`, `3D`, `imp`, `panels_hit`, `lua_filtered`).
   - JFR CPU + allocation profile (`-XX:FlightRecorderOptions:stackdepth=160`) when investigating CPU or GC overhead.
   - Real 3D GPU utilization + GPU clock speed (not just single-frame `GL_TIME_ELAPSED`, which includes CPU submission bubbles when CPU-bound).
3. Identify the **actual** dominant cost (`Main` update vs `Main` render vs `RenderThread` vs GPU vs GC vs Lua UI). Do not optimize a 0.3 ms path when a 25 ms path dominates.

### Phase 2 — Inspect Vanilla Bytecode Before Hooking
Never guess vanilla Project Zomboid internals from memory or older builds:
1. Inspect the exact Build 42.23 bytecode/decompiled method you plan to wrap or replace.
2. Check every side effect:
   - MP network fields (`NetworkZombieSimulator.isZombieSimulated`, `networkAi.wasSeparated`, `lastRemoteUpdate`, `thumpTimer`, `perObjectMultiplier`).
   - State machine transitions (`ZombieHitReactionState`, `StaggerBackState`, `ZombieFallDownState`, `FakeDeadZombieState`, `AttackState`).
   - GL state stacks (`GLStateRenderThread`, FBO/viewport, blend funcs, depth mask, clip planes, texture units).
3. Verify hook safety:
   - Add a `Switch.bit("...")` flag so the optimization can be toggled live for clean ablation without rebuilding.
   - Remember `p.call` MUST precede `p.replace` on the same target method in `*Module.java`.
   - Never import `zombie.*` in `Flag.java` (compiled prior to `pz-open.jar`).
   - Clean up any per-world caches/buffers in `World.onExit(...)` so reconnects and world reloads never leak memory or stale object references.

### Phase 3 — Enforce the Hard Invariants
Check your diff against every invariant before running a benchmark:

| Area | Hard Invariant | How it breaks if violated |
|---|---|---|
| **Impostor lifetime** | `Page.retire()` increments `volatile gen++` and waits `RETIRE_FRAMES >= 5` before reuse; `Job.done()` checks `q.gen != gen` *before* mutating slot fields. | MainThread overwrites a slot RenderThread is still drawing → random zombie teleports/face swaps. |
| **Zero flicker** | `atlas_evict == 0`, `foreign_lend == 0`, `hidden_quads == 0`. Never lend another zombie's tile; never hide unbaked zombies; draw honest 3D `model()` until own `s.ready && !s.bad`. | Popping, disappearing zombies, wrong clothes/direction flashes. |
| **Zoom transitions** | `Sched.scan()` uses `zoomHold` wide bounds during zoom changes; `Sched.models()` keeps a cull grace period (`s.visAt`); `Crowd.one()` guards `Z.NONE` / `!hasActiveModel()` with `ownReady`. | All zombies briefly drop to `Z.NONE`, get culled, and burst into >510 gray/black silhouettes for 1–2 frames on zoom-in. |
| **Negative feedback** | Under high `frameMs`, `Tune.load` increases periods (`60f / effHz`), `Crowd.budget` shrinks, and `soft` budget cannot be bypassed. | Positive-feedback death loop: lower FPS → `period=1` for everyone → even lower FPS. |
| **MP positions** | `d.sx/sy/sz` swapped ONLY inside `renderBegin`..`renderEnd` and restored defensively in `Sched.start()`. | Desynced melee/gun hits, broken door collisions, rubberbanding. |
| **UI liveliness** | `Panels` only hooks `render()`, never input `update()`. Hover, clicks, scroll, typing, timed actions, modals, and context menus force immediate redraw. | Frozen inventory lists, unresponsive "Add Server" / craft dialogs. |
| **GPU telemetry** | `Metrics` uses `GL33.GL_TIMESTAMP` pairs (`glQueryCounter`), never `GL_TIME_ELAPSED`. | `GL_INVALID_OPERATION (0x502)` when external profilers/harnesses use `GL_TIME_ELAPSED`. |

### Phase 4 — 3-Strike Stop & Rethink Rule
If a fix fails to improve the target metric, causes a regression, or produces flicker **3 times in a row**:
- **STOP** tweaking thresholds/magic numbers.
- Capture a targeted diagnostic log (e.g., logging state transitions on the exact offending frame), a JFR flamegraph, or a frame-by-frame PNG strip.
- Identify the actual root cause before writing attempt #4.

---

## 3. End-to-End Truth Protocol (Mandatory Rules for Benchmarks & Reporting)

An agent working on `pz-horde` MUST follow these rules whenever reporting results to the user or updating docs:

### Benchmark Integrity Rules
1. **Paired symmetric A/B (`A-B-B-A` or `A-B-C-C-B-A`)**: Always run `OFF` and `ON` back-to-back in the same session, same world state, same zombie count, mirrored order to cancel drift.
2. **Active input is mandatory**: Standing still on an idle camera hides HUD cache misses, turning/aiming impostor rebakes, and animation costs. Always simulate or perform real `WASD + RMB` input and zoom changes during measurements.
3. **Measure BOTH `zoom=1.25` and `zoom=1.75`**: Distant zoom stresses visible count (`vis`), GPU fillrate, and the >510 model cap; close zoom (`0.75`) stresses impostor sharpness and alpha edges.
4. **Report full frame-time breakdown, not just average FPS**: Always present:
   - Median FPS & Avg FPS
   - **1% low (`p99` ms)** and **max hitch (ms)**
   - **`Main` ms**, **`RenderThread` ms**, and **GPU ms**
   - **`z` (loaded)** and **`vis` (visible)** counts for every variant
5. **Call out measurement artifacts honestly**:
   - **FPS cap**: If a scene hits the configured FPS cap (e.g., 144 FPS on empty/storage), explicitly mark it `*(cap)*` and compare `Main ms` instead of FPS.
   - **GPU downclocking**: High-end GPUs (like RTX 5090) downclock heavily (`~1200–1650 MHz`) during CPU-bound `OFF` runs vs `~2400–2750 MHz` when patched. Always log GPU clocks and disclose clock normalization when projecting to mid-range GPUs (like RTX 3060).
   - **Visible zombie delta**: If `vis` differs between `OFF` and `ON`, state it explicitly (note: `Full` legitimately renders higher `vis`/`full` than vanilla past 510 because vanilla caps models at 510).
   - **Hardware extrapolation**: Clearly separate *measured* numbers from *projected* numbers for another CPU/GPU, and state the exact scaling formula.
6. **Never hide regressions or non-improvements**: If a scenario didn't speed up (e.g., server TPS lag, disk chunk loading, or a mod bottleneck untouched by the patch), say so plainly.

---

## 4. The 6 Mandatory Acceptance Gates (Before Shipping Any Build)

**Golden Rule:** Never release, recommend, or cite a `.zip`/`.jar` that was modified *after* running these gates. Any code edit requires rebuild → repack → re-verification.

1. **Gate 1 — Automated Flicker + Visual Inspection**
   - Run a 130+ consecutive-frame `A→B→A` flicker detector at high horde density (`~1000z`) during:
     - rapid zoom sweeps (`0.5 ↔ 0.75 ↔ 1.25 ↔ 1.75`), and
     - night + fog + flashlight movement.
   - Require `0` zombie flicker anomalies, `atlas_evict == 0`, `foreign_lend == 0`, `hidden_quads == 0`, `pzhorde_errors == 0`.
   - **Personally open and inspect actual PNG screenshots** (day, night+flashlight, zoom `0.75`, zoom `1.75`, combat, base storage) to check for silhouettes, halos, square cutouts, z-fighting, or broken HUDs.
2. **Gate 2 — Real Installer & Clean Launch**
   - Test the final packaged `.zip` on a clean copy of the game:
     - `1 Установить патч.cmd` → launch real `ProjectZomboid64.exe` and verify patch activates (`agents=1`, log confirms `работает`).
     - Re-run install (must be idempotent).
     - Toggle OFF and back ON (`3 Включить или выключить.cmd` / `pz-horde.off`).
     - `2 Удалить патч.cmd` → verify byte-exact restoration of all game files and clean launch without patch.
3. **Gate 3 — Menu & UI Liveliness**
   - Verify main-menu dialogs (e.g., "Add Server" typing & Save button) and in-game storage/inventory panels (10+ containers, scrolling, looting, tooltips) never freeze or drop input.
4. **Gate 4 — Multiplayer Soak & Reconnect**
   - Run a continuous **10-minute MP soak** (night + fog + flashlight + active movement/aiming + zoom cycling + live combat) followed by full disconnect + reconnect.
   - Require `0` disconnects, `0` pzhorde errors, `0 ms` GC stop-the-world pauses (ZGC), no FPS decay over time, and clean world/atlas cleanup on reconnect.
5. **Gate 5 — Full Paired A/B Matrix on the Final Binary**
   - Measure `OFF` vs `Safe` vs `Full` across `empty`, `storage`, `300z`, `600z`, `1000z` at both `zoom=1.25` and `zoom=1.75`.
   - Verify `Ctrl+Shift+F9` hot toggle switches all modules cleanly and flushes `TELEM` to `pz-horde.log`.
6. **Gate 6 — Independent Skeptical Audit**
   - Run a separate read-only review pass (subagent or fresh review) to check:
     - Thread races (MainThread ↔ RenderThread ↔ Watch/Pool threads), GL state/memory leaks, budget bypasses, MP desync risks.
     - Exact number-for-number consistency between raw JSON/log outputs and any report/README/release notes.
   - Fix every critical/blocker finding and re-verify before shipping.

---

## 5. Known Safe-to-Keep Backlog (Non-Blocking Hygiene)

If touching these files in a future iteration, these minor items from the v0.1.0 audit are clean wins:
- `Page.drainRetired()`: clear `s.ready = s.bad = s.miss = false` after the 5-frame drain (closes a theoretical nanosecond window if RenderThread sets `bad/miss` right as `retire()` runs).
- `Switch.pend` and `Flag.was`: mark `volatile` for strict JMM visibility across `RenderThread` / `horde-watch`.
- `CrowdDrawer.postRender()` / `drop()`: null `who[]` unconditionally so pooled drawers never retain `Slot`/`IsoZombie` refs after an exception.
- `Watch.java`: snapshot/reset frame accumulators atomically and stamp `enabled` *before* `Switch.apply()` on hot-toggle flush so the flushed pre-toggle window carries its pre-toggle label.
- `Sched.scan()`: prioritize `soft` budget by proximity (`rank`) rather than raw `zombieList` order so distant offscreen zombies never delay `why == 11` (hit-reaction/fall) updates on closer zombies.
- Linux / Steam Deck: add a shell equivalent of `installer/files/pz-horde.ps1` (the `.jar` itself is already cross-platform).
