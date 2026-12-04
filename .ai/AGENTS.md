# AGENTS.md — rules for AI agents in this repository

You are working in the Android project **InfCanvas** (infinite canvas: strokes, photos, folders/boards).
This file is the project's short-term memory for agents who have landed here for the first time.

All files for agents live in **`.ai/`**, so as not to clutter the root:

```
.ai/
├── AGENTS.md                 ← you are here: rules and pitfalls
├── docs/
│   ├── PROJECT_MAP.md        modules, layers, dependency graph, "where to put what"
│   └── TESTING.md            what to test with and how
└── skills/
    └── android-module/
        └── SKILL.md          procedures: new brush / tool / object / format
```

**Reading order before making changes:**

1. `.ai/AGENTS.md` (this file) — rules and pitfalls.
2. `.ai/docs/PROJECT_MAP.md` — modules, graph, "where to put what".
3. `.ai/docs/TESTING.md` — test stack and commands.
4. For tasks like "add a brush / tool / new object type / change the format" —
   `.ai/skills/android-module/SKILL.md`.

> The root `AGENTS.md` is **intentionally absent** (to avoid clutter), so DSH
> does not automatically load this file. If you want the rules to apply on their own —
> put either a symlink `AGENTS.md -> .ai/AGENTS.md` back in the root, or a one-line pointer
> "read .ai/AGENTS.md" (the decision is up to the human).

## Rules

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
- **Don't touch `docs/.obsidian/`** — it's an Obsidian artifact.
- **Changes to production code require a test in the same module.** Where the tests live — `.ai/docs/TESTING.md`.
- **`grep`, not guesses.** Check the dependency graph with the `scripts/check-module-boundaries.ps1` script
  (it also runs in CI), not from memory.
- **Gradle output — via `scripts/gradle-issues.ps1`.** It prints only problems and saves
  the full log in `build/logs/`; the return code matches Gradle's. You don't need to read the raw
  `gradlew` output in full — it's hundreds of lines of logs and JVM warnings.
- **Project-local skills** are wired in via `@deepseek-ai/dsh-skill-filesystem`
  (`.ai/skills`; `customSkillDirs` in
  `$DSH_HOME/profiles/<profile>/cordis.patch.yml` points to another profile name). A new skill is a directory
  `.ai/skills/<name>/SKILL.md` with frontmatter `name` + `description`.
- **Don't rename packages** without reason: packages are deliberately preserved when files are moved
  between modules — that way history and imports don't break.

## Hard invariants (violation = bug)

1. `core:domain` does not depend on Android UI/frameworks except `Uri`/`File` in ports.
   Not allowed: Compose, Room, `presentation`, `data`, `feature`.
2. `core:data` does not import `presentation`/`feature`/`core:canvas`;
   `core:canvas` does not import `core:data`/screens/features; `feature:*` do not import
   `core:data` or each other. The only place where implementations are created is `:app`
   (`AppContainer`). The graph is checked by `scripts/check-module-boundaries.ps1`.
3. **Board file format** (`core/data/.../BoardFileStorage.kt`). Currently
   `FORMAT_VERSION = 2`, and **backward compatibility has been removed** (see the file's KDoc): reading
   old versions is no longer supported. Therefore:
   - any change to the layout/field order requires either `FORMAT_VERSION++` + fixtures
     of old versions in `BoardFileStorageTest`, or a deliberate decision to reset
     compatibility (then it is mentioned in the PR and in the file's KDoc);
   - field order: `magic, version, viewport, strokes, images, settings`; inside a stroke
     `id, brush.code, color, baseSize, opacity, bounds, points`; inside an image
     `id, fileName, bounds, zIndex, isPinned, cropRect`; `settings` = palette count/colors + brush size;
   - **the brush type is written as a stable code**, not `ordinal`: `CODE_BALLPOINT = 0`,
     `CODE_HIGHLIGHTER = 3` (`brushTypeCode`/`brushTypeFromCode` in `BoardFileStorage`).
     You may reorder the `BrushType` constants, but you may not change the codes; an unknown
     code is read as `BALLPOINT`.
4. Packages `com.infinitecanvas.board.*` are the public contract between modules. **A module's namespace
   is unique** (matches its `R` class): you cannot import another module's `R`
   (except `com.infinitecanvas.designsystem.R`). In `core:data` the implementation details are
   `BoardDao`, `AppDatabase`, `BoardRepositoryImpl`, `AppSettingsStoreImpl` (all `internal`); what is
   exposed outward is the domain `BoardRepository` via `createBoardRepository(...)` and the domain
   `AppSettingsStore` via `createAppSettingsStore(...)` — and that is what `AppContainer` calls.
   `ImageAssetStorage`, `BoardFileStorage`, `ThumbnailGenerator` remain public — only `AppContainer` sees them.
5. The public API of `:core:canvas` is only `InfiniteCanvasView`, `BoardImageCache`,
   `ImageDecoder`, `computeSelectionWorldBounds`; the rest is `internal`. Feature entry points —
   `HomeRoute`/`BoardRoute`; ViewModel/controllers/HUD are module details.
6. Canvas performance: in the draw phase `InfiniteCanvasView`/`renderer/*` **must not
   allocate** (`Path`, `Rect`, `Offset`, lists) — reuse `CanvasRenderState`.
7. **Room schema** (`core/data/.../db/AppDatabase.kt`): `version = 2`, `exportSchema = true`
   (json schemas in `core/data/schemas/` are committed). **There are no migrations** —
   `fallbackToDestructiveMigration(dropAllTables = true)` is set: when `version` grows, the database
   is recreated from scratch, and the user's boards and folders are lost. This is a deliberate decision
   by the owner; any change to entities = `version++` + an explicit mention that data
   will be reset. Don't add `Migration` "for the future" without a request.
8. **Sorting and pinning on Home** live in the domain: `List<BoardSummary>.sortedForDisplay(BoardSortOrder)`
   (`core/domain/model/BoardModels.kt`), not in SQL. Pinned boards are **always** first
   under any order; `BoardSortOrder` is a presentation enum (safe to reorder),
   not to be confused with `BrushType`. Pinning does not touch `updated_at`.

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
- **Unified undo/redo** — history lives in `BoardViewModel` (`undoStack`/`redoStack` of
  `BoardSnapshot(strokes, images, selectedStrokeIds)`), not in the controllers. Controllers call
  `onBeforeMutation()` (→ `recordHistory`) **before** mutating; `BoardSnapshot` holds `PersistentList`
  references, so snapshots are cheap. Don't reintroduce per-controller `undoStack`s; `undo()`/`redo()`
  restore strokes + images + selection together. Image **deletion** is undoable via deferred file
  cleanup (`BoardImageController.removedFileNames` → `cleanupRemovedFiles` at persist); other image
  edits (add/move/resize/pin/crop) are not in history.
- **Two different settings mechanisms — don't mix them.** `BoardSettings` (per-board palette + brush
  size) is stored **in the board file** (`BoardDocument.settings`). `AppSettings`
  (`scribbleEraseEnabled`, `airSelectDeleteEnabled`) is **app-global** and stored in SharedPreferences
  via the `AppSettingsStore` port. Both `HomeViewModel` and `BoardViewModel` take `AppSettingsStore`
  via the constructor; tests use `FakeAppSettingsStore` from `:core:testing`.
- **Feature flags** — scribble-erase (`BoardStrokeController.scribbleEraseEnabled`, BALLPOINT only:
  `StrokeCrossing` requires ≥4 steep crossings (angle ≥ 25°) with alternating sign, and the scribble
  stroke itself is removed together with the crossed strokes) and air select/delete
  (`StylusButtonManager`, only while the S-Pen button is held) are gated by `AppSettings`. Toggle them
  in the Home settings dialog, not by hardcoding.
- **Eraser/highlighter sizing** — eraser radius = `baseSize × 2` (min 8px) via `eraserScreenRadiusPx`;
  highlighter chisel angle is `BrushDefaults.HIGHLIGHTER_CHISEL_ANGLE_DEG = 60°` (horizontal strokes
  wider than vertical). Both feed the renderer and hit-test — change them in one place.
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