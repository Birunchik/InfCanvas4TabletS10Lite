# PROJECT_MAP — InfCanvas project map

Documents for agents live in `.ai/` (`AGENTS.md`, `docs/PROJECT_MAP.md`, `docs/TESTING.md`,
`skills/`), so as not to clutter the repository root.

Update this file when the module structure or the dependency graph changes.
The numbers (files/lines) are a snapshot as of the last update date; verify with `git ls-files`.

## 1. Modules

| Module | Type | What's inside | Public entry point |
|---|---|---|---|
| `:app` | Android application | `MainActivity`, `AppContainer.kt`, `AppNavHost.kt`, manifest, icons, backup/file_paths, smoke tests | `MainActivity` → `AppNavHost` |
| `:core:domain` | Android library (no Compose/Room) | `model/` (`BoardSettings`, `AppSettings`, `CropRect`, `BoardSortOrder`/`sortedForDisplay`), `spatial/` (`Quadtree`, `LassoSelector`, `StrokeCrossing`), `repository/` (`BoardRepository`), `port/` (`ImageStore`, `BoardThumbnailer`, `AppSettingsStore`) | Kotlin classes and interfaces |
| `:core:data` | Android library (Room + files) | `local/db/` (Room), `local/storage/` (`BoardFileStorage`, `ImageAssetStorage`, `ThumbnailGenerator`, `AppSettingsStoreImpl`), `repository/BoardRepositoryImpl` | port implementations; created in `AppContainer` |
| `:core:canvas` | Android library (Compose) | `InfiniteCanvasView`, `gestures/` (`StylusButtonManager` — hover + air delete), `renderer/`, `StrokeGeometryCache`, `BoardImageCache` | `InfiniteCanvasView`, `BoardImageCache`, `ImageDecoder`, `computeSelectionWorldBounds` |
| `:core:designsystem` | Android library (Compose) | `presentation/theme/ui/` (`Theme`, `Color`, `Type`), `colors.xml`, `themes.xml`, `app_name` | `InfCanvasTheme`, theme resources |
| `:core:testing` | Android library | `FakeBoardRepository`, `FakeImageStore`, `FakeBoardThumbnailer`, `FakeAppSettingsStore`, `MainDispatcherRule`, `FakeClock`, `*Fixtures` | test fixtures (only `testImplementation`/`androidTestImplementation`) |
| `:feature:home` | Android library (Compose) | `HomeScreen`, `HomeViewModel` (filter/search/sorting/multi-select + app settings), cards, dialogs (create board, folder with color, search, **settings**), sidebar, `strings.xml` | `HomeRoute` |
| `:feature:board` | Android library (Compose) | `BoardScreen`, `BoardViewModel` (unified undo/redo history, crop state, settings), 4 controllers, `BoardHeaderBar`/`BoardTopBar`/`BoardBottomHud`, palette, `strings.xml` | `BoardRoute` |

`build-logic/` — an included build with the convention plugins `infcanvas.android.library`
and `infcanvas.android.compose` (compileSdk 37.1, minSdk 31, Java 11, Compose, testOptions).
Applied in all library modules (`:core:*`, `:feature:*`); `:app` stays
on the application plugin and sets its own buildType settings.

## 2. Dependency graph (actual)

```
:app ──> :feature:home ──> :core:designsystem
 │             └────────> :core:domain
 ├──> :feature:board ──> :core:canvas ──> :core:domain
 │             └────────> :core:domain
 ├──> :core:data ───────> :core:domain
 └──> :core:designsystem

test-only: modules ──> :core:testing ──> :core:domain
```

- `:app` needs `:core:data` only for `AppContainer`; nobody else goes into data.
- `:feature:*` do not depend on `:core:data` or on each other.
- `:core:canvas` does not depend on data/screens/features.
- In `:core:data`, **Room is wired in via `implementation`** (the debt is closed). To make this
  possible, the DAO and `BoardRepositoryImpl` are declared `internal`, and what is exposed outward is the
  domain `BoardRepository` via `createBoardRepository(context, fileStorage, imageStore)`.
  A public Room-annotated type would force Room to stay in `api` (Kotlin requires
  supertypes on the compile classpath), and DAGP confirmed this with an `api` suggestion.

**Verification rule:** `pwsh scripts/check-module-boundaries.ps1` (exit 1 on violation:
forbidden project dependencies, layer imports, foreign `R`, duplicate namespace).
It also runs in the CI `boundaries` job.

## 3. Where to put code (decision by layer)

| Task | Where to go | Test in … |
|---|---|---|
| Model / geometry / rule | `core:domain/.../model` or `/spatial` | `core:domain/src/test` (JVM, no Robolectric) |
| Data access contract | `core:domain/.../repository` (interface) or `.../port` | fakes in `:core:testing` |
| Storage (DB, files, preview) | `core:data` | `core:data/src/test` (Robolectric) |
| Rendering and gestures | `core:canvas/.../presentation/canvas/**` | `core:canvas/src/test` + `src/androidTest` |
| Screen state | `feature/<screen>/...` (`*Controller`, `*ViewModel`) | `feature/<screen>/src/test` |
| Screen UI / HUD | `feature/<screen>` | `feature/<screen>/src/androidTest` |
| Theme, colors, typography | `core:designsystem` | — |
| Fixtures and fakes | `core:testing/src/main` | — |
| Composition root | `app/.../AppContainer.kt` | — |

## 4. Key classes by subsystem

- **Data:** `BoardRepositoryImpl` ("file → Room" order), `BoardFileStorage`
  (binary format v2: strokes/images/`settings`/`cropRect`), `ImageAssetStorage` (import, EXIF, downsample),
  `ThumbnailGenerator`, `AppSettingsStoreImpl` (SharedPreferences, exposed via `createAppSettingsStore`).
- **Domain:** `Stroke`/`WorldBounds` (we maintain the `min <= max` invariant ourselves), `Brush.calculateWidth`
  (the single source of width — don't duplicate), `Quadtree` (not thread-safe, Main only),
  `StrokeCrossing` (proper-spelling segment crossings for scribble-erase), `CropRect`
  (normalized non-destructive crop), `BoardSettings` (per-board palette/brush size, persisted in the board
  file), `AppSettings` + `AppSettingsStore` (app-global feature flags).
- **Canvas:** `InfiniteCanvasView` (a single Canvas, layer order), `CanvasGestureHandler`
  (gesture priorities matter; `internal`), `CanvasRenderState` (allocation-free buffers),
  `StrokeGeometryCache` (`internal`), `StylusButtonManager` (eraser/lasso hover cursors + air select/delete),
  `ImageGestureHandler` (image drag/resize + crop corners), `OverlayRenderer` (selection/eraser/lasso/crop overlays).
- **Screens:** `BoardRoute` → `BoardViewModel` (unified undo/redo history of strokes+images+selection,
  crop state, app settings) + 4 controllers (stroke/image/tool/viewport); `HomeRoute` → `HomeViewModel`
  (filter, search, `BoardSortOrder`, multi-select `selectionMode`, app settings + one-shot events
  for navigation/errors). The board order is computed by the domain: `sortedForDisplay(BoardSortOrder)`.

## 5. Storage contracts

### 5.1 Board format (file)

`core/data/.../storage/BoardFileStorage.kt`: `MAGIC = "ICB1"`, `FORMAT_VERSION = 2`,
current version only (old ones are not read). Fields: `viewport → strokes → images → settings`;
inside a stroke the brush type is written as a stable code (`CODE_BALLPOINT = 0`,
`CODE_HIGHLIGHTER = 3`), not `ordinal`, so the order of `BrushType` is not part of the file.
`settings` carries the per-board palette (max 10) and brush size; each image also carries a
normalized `cropRect` (non-destructive crop). Counters from the file are clamped by
`MAX_STROKE_COUNT/MAX_POINT_COUNT/MAX_IMAGE_COUNT/MAX_PALETTE_COUNT` (OOM protection).

### 5.2 Room schema (metadata)

`core/data/.../db/AppDatabase.kt`: `version = 2`, `exportSchema = true`; json schemas
live in `core/data/schemas/...` and are committed together with entity changes.

**There are no migrations** — `fallbackToDestructiveMigration(dropAllTables = true)` is used.
This is a deliberate decision (a single-user project): when `version` grows, the database
is recreated from scratch, and the user's boards/folders are lost. Therefore:

- any change to entities requires `version++` and a mention in the PR that data will be reset;
- don't add `Migration` "for the future" without the owner's request.

Key fields: `boards.is_pinned` (INTEGER 0/1, introduced in v2), `folders.color_argb`
(folder icon color), `boards.thumbnail_path` (COALESCE on write).
Pinning does **not** change `updated_at` — see `BoardDao.setBoardPinned`.

### 5.3 App settings (SharedPreferences)

`core/data/.../storage/AppSettingsStoreImpl.kt` (internal) stores the app-global flags
`scribbleEraseEnabled` and `airSelectDeleteEnabled` in `infcanvas_settings`; the domain
`AppSettingsStore` is exposed via `createAppSettingsStore(context)` and injected by `AppContainer`
into `HomeRoute`/`BoardRoute`. This is **separate** from `BoardSettings` (per-board palette + brush
size, which live in the board file). Editing the toggles happens in the Home settings dialog.

## 6. Useful commands

```bat
:: module dependency graph
.\gradlew.bat :app:dependencies --configuration debugCompileClasspath
:: check module boundaries
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check-module-boundaries.ps1
:: dependency analysis (DAGP)
.\gradlew.bat buildHealth
:: list files and module size
git ls-files "core/**/*.kt" "feature/**/*.kt" "app/src/**/*.kt"
```

## 7. Documents in `docs/`

- `EXTENDING.md` — how to add features (brushes, tools, objects); the paths correspond to
  the module structure (canvas → `core/canvas`, board → `feature/board`).
- `.ai/docs/TESTING.md` — test stack and run commands.