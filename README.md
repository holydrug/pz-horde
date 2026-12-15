# pz-horde

[Русская версия (README.ru.md)](README.ru.md)

Client-side Java performance patch for **Project Zomboid Build 42.23** (Windows 10/11).

We wrote this because our 4-player co-op server (~150 mods, blood moon hordes) was dropping to 12–19 FPS whenever 600–1000 zombies showed up at the base gate, and anything past vanilla's 510-model cap turned into black silhouettes.

It is a `-javaagent` patch that runs purely on your PC. Servers do not need it. It does not ship any game files or game classes — only our code and the install/uninstall scripts.

![Vanilla OFF vs pz-horde Full at ~1000 zombies](docs/img/compare-1000z.gif)

---

## Where it helps (and where it doesn't)

**Big gains (4× to 7× FPS):**
- Large hordes (300 to 1000+ zombies) in singleplayer or multiplayer — both median FPS and 1% lows (`p99` drops from ~120 ms to ~22–25 ms).
- Heavy modpacks with lots of per-frame Lua listeners and HUD overlays.
- Visuals past 510 visible zombies: vanilla turns the outer crowd into black silhouettes; the `Full` build keeps 650+ visible zombies in full color with clothes and shadows.
- Mid-range GPUs (like RTX 3060) in dense hordes: the `Full` build cuts render-thread time roughly in half and lowers GPU load by ~25–30% compared to pure CPU fixes.

**Modest gains:**
- Base / storage with many containers and open inventory panels: main thread drops ~30–35% (`5.5 ms → 3.6 ms` in our 14-container storage test) by caching static UI panels while keeping hover, clicks, scrolling, and typing instant.
- Quiet areas with 30–60 zombies: smoother frame pacing and much lower GC allocation rate (we removed ~80% of per-frame zombie state iterator allocations).

**Where it will NOT help:**
- Server-side TPS lag or bad network ping.
- Disk/chunk-loading stutters when driving fast on an HDD or low RAM / Windows pagefile swapping.
- Other game versions — it checks class hashes at startup and disables itself automatically if Build 42.23 changes (so an update won't break your game).
- Public MP servers that reject modified clients (`agents=1` shows in the bottom-right version string). Check with your server admin first; on private/co-op servers and SP it works fine.

---

## Benchmarks

![Benchmark chart: Median FPS and 1% low p99 ms](docs/img/fps-chart.png)

Tested on a 150-mod MP world with active player input (`WASD` + `RMB` aiming + camera movement), ZGC `-Xmx6g`, 1080p, `tieredZombieUpdates=true`, `bloodDecals=10`, `maxActiveRagdolls=20`, `frameRate=144`, pinned to 6 P-cores / 12 threads (`0x0FFF`) to match a mid-range Ryzen 5 5600 class CPU. Paired `A-B-C-C-B-A` runs, 2×10 s per scene.

| Scene | Zoom | Vanilla (`tiered=on`) | `Safe` (no impostors) | `Full` (with impostors) | Main ms (`OFF → Full`) | RenderThread ms (`OFF → Full`) | 1% low p99 (`OFF → Full`) |
|---|---:|---:|---:|---:|---:|---:|---:|
| Empty (`z=56`) | 1.25 | 99.2 FPS | 144.0 *(cap)* | **144.0** *(cap)* | 10.1 → 5.3 | 5.4 → 4.8 | 15.2 → 8.0 ms |
| Storage (14 containers) | 1.25 | 144.0 *(cap)* | 144.0 *(cap)* | **144.0** *(cap)* | 5.5 → 3.6 | 4.4 → 4.1 | 14.1 → 12.9 ms |
| 300 zombies (`vis ~160`) | 1.25 | 38.2 FPS | 131.4 FPS | **144.0** *(cap)* | 26.1 → 7.0 | 12.8 → 6.0 | 36.5 → 10.6 ms |
| 600 zombies (`vis ~400`) | 1.25 | 19.2 FPS | 79.9 FPS | **105.3 FPS** | 56.4 → 9.8 | 21.4 → 7.2 | 81.8 → 17.4 ms |
| 1000 zombies (`vis ~650`) | 1.25 | 12.5 FPS | 66.4 FPS | **86.5 FPS** | 84.1 → 11.9 | 29.0 → 7.9 | 115.9 → 22.6 ms |
| 300 zombies (`vis ~180`) | 1.75 | 34.5 FPS | 107.8 FPS | **133.1 FPS** | 28.9 → 7.9 | 15.3 → 7.2 | 40.0 → 12.4 ms |
| 600 zombies (`vis ~420`) | 1.75 | 18.8 FPS | 70.3 FPS | **91.9 FPS** | 57.3 → 11.3 | 23.6 → 8.7 | 82.1 → 20.2 ms |
| 1000 zombies (`vis ~664`) | 1.75 | 12.6 FPS | 60.2 FPS | **84.0 FPS** | 84.5 → 12.3 | 31.4 → 8.8 | 120.5 → 24.6 ms |

**Honest notes on the numbers:**
- Empty, Storage, and `300z Full (1.25)` hit the 144 FPS cap — compare the `Main ms` column there instead of FPS.
- Patched runs actually drew **15–22% more visible zombies** than vanilla at 600–1000z (`650–664` vs `541–543`), because vanilla drops models past 510.
- Real-world projection for a **Ryzen 5 5600 + RTX 3060 (1080p)** with `Full`: roughly **80–95 FPS** at 300z, **60–73 FPS** at 600z, and **55–60 FPS** at 1000z (up from 10–14 FPS).
- Also tested a continuous **10-minute MP soak** at night with fog, flashlight, active zoom cycling (`0.75/1.25/1.75`), live combat, and disconnect/reconnect (`z=1237` on rejoin): `87–113 FPS` steady state, `0` errors, `0 ms` GC pauses.

---

## Visuals & flicker testing

Impostor/atlas patches usually have a bad reputation because sprites flicker on zoom changes, flash under flashlights, or swap faces when atlas slots get evicted. We treated flickering as a hard blocker:

- **No foreign sprite lending, no hidden quads, no occupied atlas evictions** — a zombie stays a real 3D model until its own atlas tile is finished rendering, and retired slots wait 5 frames before reuse (`atlas_evict=0, foreign_lend=0, hidden_quads=0`).
- **Automated 130-frame `A→B→A` flicker scan** at 1000 zombies (`vis=720`):
  - Rapid zoom sweep `0.5 ↔ 0.75 ↔ 1.25 ↔ 1.75`: **`Full` = 0 events** (vanilla `OFF` = 114 events, including silhouette popping and UI jitter).
  - Night + flashlight movement: **`Full` = 0 events** (vanilla `OFF` = 79 events).

### Side-by-side at ~1000 zombies (`zoom 1.75`)
![Side-by-side comparison at 1000 zombies](docs/img/compare-1000z-sidebyside.png)

### Zoom levels at night with fog & flashlight (`0.75 / 1.25 / 1.75`)
![Zoom levels at night with fog and flashlight](docs/img/zoom-levels.gif)

<details>
<summary>More screenshots (night combat & base storage)</summary>

![Night combat at gate](docs/img/night-combat.png)
![Base storage with open inventory](docs/img/storage.png)

</details>

---

## Which download should I pick?

Grab the zip from [Releases](https://github.com/holydrug/pz-horde/releases):

- **`pz-horde-full-b42.23.zip`** *(recommended)* — all modules (`sched, render, anim, perf`). Fastest FPS, lowest GPU load, removes the >510 black silhouette cap.
- **`pz-horde-safe-b42.23.zip`** — everything except `render` impostors (`sched, anim, perf`). Leaves zombie rendering 100% native 3D models. Still ~5× faster than vanilla on 1000z; good fallback if you want zero rendering changes.

---

## Install & live A/B test (`Ctrl+Shift+F9`)

1. **Close Project Zomboid.**
2. **Unzip** the archive into any folder and run **`1 Установить патч.cmd`** (auto-finds your Steam PZ folder; Windows SmartScreen may ask you to click *More info → Run anyway* because the script isn't code-signed — you can inspect [pz-horde.ps1](installer/files/pz-horde.ps1) first).
3. **Launch PZ through Steam** as usual.
4. **Test it live yourself:** once you're in a crowd, press **`Left Ctrl + Left Shift + F9`**. The patch toggles OFF and ON instantly without restarting, shows a small halo text above your character, and writes a `TELEM` summary line to `C:\Users\<you>\Zomboid\pz-horde.log`.

**To uninstall:** close the game and run **`2 Удалить патч.cmd`**. Every modified file (`ProjectZomboid64.json` and `.bat` launchers) is restored byte-for-byte from `.before-pz-horde` backups.

---

## What the patch actually changes under the hood

- **`sched` (negative-feedback update scheduler + fast paths)**: replaces vanilla's per-frame zombie update cost with distance/visibility tiers and a strict per-frame budget that backs off under load instead of spiraling. Nearby, attacking, burning, highlighted, and vehicle-colliding zombies always stay at full 60 Hz (`period=1`). Eliminates `ArrayList$Itr` allocations in `StateMachine.getMinimumSimulationLevel()` and caches `NetworkZombieComponent` inside `separate()`.
- **`anim` (parallel bone/animation caching)**: caches bone matrices by update tick and runs skinning off the main thread.
- **`render` (`Full` only — impostor atlas)**: renders distant non-interacting zombies into premultiplied-alpha texture atlases (`GL_NEAREST`, back-to-front depth sort, 5-frame deferred slot retirement, light gain clamp for flashlights). Close zombies (`36–72` depending on zoom) and any highlighted/attacking/crawling/burning/ragdoll zombies stay native 3D models.
- **`perf` (UI & Lua overhead)**: caches static HUD panels (`Panels.java`) while immediately bypassing cache on hover, clicks, wheel, typing, and menus; filters no-op per-frame Lua event callbacks for known mods; batches blood decals.
- **`core` (safety, telemetry, hot toggle)**: verifies bytecode hashes on startup, auto-disables any module that throws 3 errors in a minute, logs `TELEM` lines (`Main`, `RThr`, `GL_TIMESTAMP` GPU ms, GC pauses, `atlas_evict/foreign_lend/hidden_quads`) to `pz-horde.log`, and handles `Ctrl+Shift+F9`.

---

## Building from source

Requires JDK 25+ (with `jdk.incubator.vector`) and your own copy of Project Zomboid Build 42.23 (`projectzomboid.jar`):

```bash
export PZ_JAR="/path/to/ProjectZomboid/projectzomboid.jar"
./build.sh full sched,render,anim,perf
./build.sh safe sched,anim,perf
./installer/pack.sh build/full/pz-horde.jar
```

The installer script (`installer/files/pz-horde.ps1`) is Windows-only for now, though `pz-horde.jar` itself is standard Java and can be passed via `-javaagent:pz-horde.jar` on Linux / Steam Deck.

## License

MIT — see [LICENSE](LICENSE).
