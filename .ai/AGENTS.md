# AGENTS.md — rules for AI agents in this repository

You are working in the Android project **InfCanvas** (infinite canvas: strokes, photos, folders/boards).
This file is the project's short-term memory for agents who have landed here for the first time.

All files for agents live in **`.ai/`**, so as not to clutter the root:

```
.ai/
├── AGENTS.md                 ← you are here: rules and pitfalls
├── docs/
│   ├── PROJECT_MAP.md        modules, layers, dependency graph, "where to put what"
│   ├── TESTING.md            test suites and commands
│   ├── APP_STYLE.md          Home and Board visual conventions
│   └── HANDWRITING_ROADMAP.md  formula collection and recognition experiments
└── skills/
    ├── android-module/
    │   └── SKILL.md          procedures: new brush / tool / object / format
    └── android-profiler/
        └── SKILL.md          procedures: memory / CPU / FPS / leak / ANR profiling
```

Use the skill paths below if the runtime does not list the project skills.

**Reading order before making changes:**

1. `.ai/AGENTS.md` (this file) — rules and pitfalls.
2. `.ai/docs/PROJECT_MAP.md` — modules, graph, "where to put what".
3. `.ai/docs/TESTING.md` — test stack and commands.
4. For tasks like "add a brush / tool / new object type / change the format" —
   `.ai/skills/android-module/SKILL.md` (skill `android-module`).
5. For "memory leak / ANR / jank / high CPU / profile before and after" —
   `.ai/skills/android-profiler/SKILL.md` (skill `android-profiler`): ADB/Perfetto
   commands, `dumpsys meminfo`/`gfxinfo`, LeakCanary, heap dumps.
6. For UI work read [APP_STYLE.md](docs/APP_STYLE.md). For formula experiments see
   [HANDWRITING_ROADMAP.md](docs/HANDWRITING_ROADMAP.md).

Keep the root `AGENTS.md` a short pointer. Edit the rules here.

## Rules

- **Tool choice is not a judgement call.** "Use `codegraph_explore` first" below and "use `grep`" in
  this file's history are the same instruction at different levels: CodeGraph for locating code,
  callers and blast radius; `grep` (and the `grep` tool) for **literal text** — doc drift, strings,
  config keys. Neither replaces the other, and neither replaces actually reading the file before you
  edit it.
- **CodeGraph (Priority Search).** If the tool
  `mcp__codegraph__codegraph_explore` is present in the session, use it **first** for locating
  symbols and files, dependency analysis, callers and blast radius, passing
  `projectPath: "C:/Users/sobol/AndroidStudioProjects/InfCanvas"`. If it is absent (an MCP server
  can fail to connect, and a missing tool is not a refusal — it means fall back), use the built-in
  `read`/`grep`. Never claim a CodeGraph lookup you did not make. If it returns `"no tests found"`,
  treat that as a signal to write the missing tests.
- **Architecture and boundaries.** Verify the dependency graph using `scripts/check-module-boundaries.ps1` (it also runs in CI), not from memory. For specific caller/callee relationships and class connections, use `codegraph_explore`.
- **Gradle.** In the sandbox `gradlew` fails on the lock `~/.gradle/wrapper/dists/...zip.lck`.
  For build checks, pass isolated directories **inside the workspace**:
  ```powershell
  $env:GRADLE_USER_HOME = Join-Path (Get-Location) 'build/.gradle-home'
  $env:ANDROID_USER_HOME = Join-Path (Get-Location) 'build/.android-home'
  # sdk.dir in local.properties stores Java-escaped colons (\:) — they need to be unescaped
  $env:ANDROID_SDK_ROOT = (Select-String -Path local.properties -Pattern 'sdk\.dir=(.*)' |
        ForEach-Object { $_.Matches[0].Groups[1].Value }) -replace '\\:', ':'
  ```
  (the first run will re-download Gradle into `build/.gradle-home` — this is slow, and the
  android plugin, Compose and tests have not yet been verified in this mode: mark conclusions as
  unverified if no run was performed).
- **Commits — only by agreement.** Messages: `type(scope): description` (see `git log`).
  Do not run `git commit` or `git push` until the user asks.
- **Changes to production code require a test in the same module.** Where the tests live — `.ai/docs/TESTING.md`.
- **Gradle output — via `scripts/gradle-issues.ps1`.** It prints only problems and saves
  the full log in `build/logs/`; the return code matches Gradle's. You don't need to read the raw
  `gradlew` output in full — it's hundreds of lines of logs and JVM warnings.
- **Project-local skills** — `.ai/skills/<name>/SKILL.md` with frontmatter `name` + `description`
  (valid YAML: a description containing `: ` must be quoted, otherwise the file is skipped
  **silently** and the skill never appears in the catalog). They are loaded by
  `@deepseek-ai/dsh-skill-filesystem` from the **host** `skill-filesystem` row in
  `$DSH_HOME/profiles/<profile>/cordis.patch.yml`, which must set, in one row:
  `disabled: false` (dsh-web-app disables the host row — presets own their own discovery, so
  without it the patch changes nothing), a distinct `providerName` (not `filesystem`, which the
  `standard` preset already uses), `includeDefaultRoots: false` and
  `customSkillDirs: ["<repo>/.ai/skills"]` (`.dsh/skills`, `.agents/skills` and `~/.dsh/skills`
  are scanned by the preset anyway, so enabling defaults here would duplicate skills). The
  catalog refreshes live — a new `SKILL.md` (or an edited `description`) shows up without a restart.
- **Don't rename packages** without reason: packages are deliberately preserved when files are moved
  between modules — that way history and imports don't break.
## Hard invariants (violation = bug)

1. `core:domain` does not depend on Android UI/frameworks except `Uri`/`File` in ports.
   Not allowed: Compose, Room, `presentation`, `data`, `feature`.
2. `core:data` does not import `presentation`/`feature`/`core:canvas`;
   `core:canvas` does not import `core:data`/screens/features; `feature:*` do not import
   `core:data` or each other. The only place where implementations are created is `:app`
   (`AppContainer`). The graph is checked by `scripts/check-module-boundaries.ps1`.
3. **Board file format** (`core/data/.../BoardFileStorage.kt`). Layout is `FORMAT_VERSION = 2`,
   backward compatibility **removed**. Any layout change = `FORMAT_VERSION++` + fixtures
   (or a deliberate reset, mentioned in the PR and the file's KDoc). Brush type is a stable code,
   not `ordinal`; you may reorder `BrushType`, you may not change the codes. The full field order,
   the codes and the length limits are in `.ai/docs/PROJECT_MAP.md` §5.1; the procedure —
   `.ai/skills/android-module/SKILL.md` §4.
4. Packages `com.infinitecanvas.board.*` are the public contract between modules. **A module's namespace
   is unique** (matches its `R` class): you cannot import another module's `R`
   (except `com.infinitecanvas.designsystem.R`). In `core:data` the implementation details are
   `BoardDao`, `AppDatabase`, `BoardRepositoryImpl`, `AppSettingsStoreImpl` (all `internal`); what is
   exposed outward is the domain `BoardRepository` via `createBoardRepository(...)` and the domain
   `AppSettingsStore` via `createAppSettingsStore(...)`. The same pattern applies to
   `BoardTransfer` and `FormulaStore`. `AppContainer` also supplies `AtomicLongIdGenerator` as `IdGenerator`.
   `ImageAssetStorage`, `BoardFileStorage`, `ThumbnailGenerator` remain public — only `AppContainer` sees them.
5. The public API of `:core:canvas` is only `InfiniteCanvasView`, `BoardImageCache`,
   `ImageDecoder`, `LassoMode`, `computeSelectionWorldBounds`; the rest is `internal`. Feature entry points —
   `HomeRoute`/`BoardRoute`/`SettingsRoute`; ViewModel/controllers/HUD are module details.
6. Canvas performance: in the draw phase `InfiniteCanvasView`/`renderer/*` **must not
   allocate** (`Path`, `Rect`, `Offset`, lists) — reuse `CanvasRenderState`.
7. **Room schema** (`core/data/.../db/AppDatabase.kt`): `version = 2`, **destructive migration** —
   `fallbackToDestructiveMigration(dropAllTables = true)`, so any entity change (`version++`) wipes the
   user's boards and folders. Deliberate; don't add a `Migration` "for the future". Details —
   `.ai/docs/PROJECT_MAP.md` §5.2.
8. **Sorting and pinning on Home** are done in the domain — `List<BoardSummary>.sortedForDisplay(...)`,
   not in SQL; **pinned boards are always first**. `BoardSortOrder` is a presentation enum (safe to
   reorder), unlike `BrushType` (stable codes). See `.ai/docs/PROJECT_MAP.md` §5.4.

## Known pitfalls

- **Gradle wrapper lock** — see the Gradle rule above.
- **Convention plugins** — `build-logic/` (included build). Libraries apply
  `id("infcanvas.android.library")` or `id("infcanvas.android.compose")` and set only
  `namespace`; compileSdk/minSdk/Java/testOptions are already there. Don't duplicate them in modules.
- **Compose stability config** — `gradle/stability_config.conf`; Compose modules reference
  it via `rootProject.file(...)`. When adding a stable domain class
  (passed into a @Composable), add it here too.
- **`:core:data` tests** — Robolectric `@Config(sdk = [31])`; `isIncludeAndroidResources = true`
  is already enabled. `@GraphicsMode(NATIVE)` is needed only for bitmap tests
  (`ThumbnailGeneratorTest`, `ImageAssetStorageTest`) — don't copy it mechanically.
- **`:core:domain` tests** — pure JVM (JUnit + Truth), no Robolectric or MockK.
- **`BoardViewModelTest`** (in `:feature:board`) drives the debounce with virtual time:
  `StandardTestDispatcher` + `advanceTimeBy`, not `Unconfined`.
- **`:core:canvas` androidTest** use `FakeImageStore` from `:core:testing`, not the
  real `ImageAssetStorage` (otherwise the test pulls in `:core:data`).
- **Unified undo/redo** — history lives in `BoardHistory` owned by `BoardViewModel` (`undoStack`/`redoStack` of
  `BoardSnapshot(strokes, images, selectedStrokeIds, selectionContour)`), capped at 40 undo steps.
  Call `onBeforeMutation()` before an undoable edit. Restore both the selected IDs and contour in
  `applySnapshot`. Image deletion records a step. Other image edits do not create their own steps.
  At persistence, `cleanupRemovedFiles` must protect filenames in the current document and both
  stacks via `BoardHistory.protectedImageFileNames`.
- **Two different settings mechanisms — don't mix them.** `BoardSettings` (per-board palette + brush
  size) is stored **in the board file** (`BoardDocument.settings`). `AppSettings`
  (`scribbleEraseEnabled`, `airSelectDeleteEnabled`, `boardGrid`) is **app-global** and stored in SharedPreferences
  via the `AppSettingsStore` port. `HomeViewModel`, `SettingsViewModel` and `BoardViewModel` take `AppSettingsStore`
  via the constructor; tests use `FakeAppSettingsStore` from `:core:testing`.
- **Feature flags** — For scribble-erase (`BoardStrokeController.scribbleEraseEnabled`, BALLPOINT only),
  `ScribbleGesture` detects a zigzag with at least four passes. `StrokeCrossing` selects targets by
  mask coverage, without requiring literal intersections. With targets, the gesture and targets
  disappear in one history step. Without targets, the stroke remains. Both scribble-erase and air select/delete
  (`StylusButtonManager`, only while the S-Pen button is held) are gated by `AppSettings`. Toggle them
  on the settings screen, not by hardcoding.
- **Eraser sizing** — `eraserScreenRadiusPx` (`core/canvas/.../gestures/CanvasGestures.kt`):
  radius = `baseSize × 2` (min 8px), consumed by the eraser hit-test and the hover cursor.
  **Highlighter sizing** — `BrushDefaults` (`core/domain/.../model/BrushDefaults.kt`, no Android
  dependencies): `HIGHLIGHTER_WIDTH_MULTIPLIER = 6.0` and `HIGHLIGHTER_CHISEL_ANGLE_DEG = 60°`
  (horizontal strokes come out wider than vertical). Check `Brush.calculateWidth`,
  `StrokeGeometryBuilder.kt` and `ThumbnailStrokeRenderer.kt` together. `Quadtree` estimates hit-test
  half-width separately and `Stroke.create` computes bounds padding with its own multipliers.
- **Fixtures** — only `:core:testing`; don't duplicate `BrushFixtures`/`StrokeRealFixtures`
  between `test` and `androidTest`.
- **Long press in the sidebar** — `FolderSidebarItem` does NOT use `NavigationDrawerItem`:
  it has its own `clickable`, which after a long-press still calls `onClick`
  and collapses selection mode. The element is built with its own `Row` + `combinedClickable`
  (a single tap/long-press handler). Don't bring `detectTapGestures` back here next to `onClick`.
- **Background for clearing selection** (`BoardsGridPane`) — `clickable(indication = null,
  interactionSource = ...)`, otherwise a dark ripple wave passes over the screen.
  Multi-select of boards and folders is mutually exclusive (`selectionMode` in
  `HomeUiState`).
- **CI** — `.github/workflows/ci.yml`; module boundaries are checked by
  `scripts/check-module-boundaries.ps1` in the `boundaries` job, dependencies — `buildHealth`
  in the `dependency-analysis` job. Before referring to CI, make sure the run is actually green.
- **Performance work is measured, not asserted.** A canvas/gesture/format change "because it's
  faster" needs numbers from a device: `Janky frames` from `dumpsys gfxinfo` and `TOTAL PSS` from
  `dumpsys meminfo`, taken **before and after** — procedure in
  `.ai/skills/android-profiler/SKILL.md`. Keep `.hprof`/`.trace`/`.perfetto-trace` out of git
  (write to `build/` or delete them); a profiler run is not a substitute for the unit test that
  `.ai/docs/TESTING.md` requires.
