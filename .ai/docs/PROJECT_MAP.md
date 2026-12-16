# PROJECT_MAP — InfCanvas project map

Check [settings.gradle.kts](../../settings.gradle.kts) for module membership and each
`build.gradle.kts` for direct dependencies. Update this map when either changes.

## 1. Modules

| Module | Type | What's inside | Public entry point |
|---|---|---|---|
| `:app` | Android application | `MainActivity`, `AppContainer.kt`, `AppNavHost.kt`, manifest, icons, backup/file_paths, smoke tests | `MainActivity` → `AppNavHost` |
| `:core:domain` | Android library (no Compose/Room) | `model/` (`BoardSettings`, `AppSettings`, `CropRect`, `BoardSortOrder`/`sortedForDisplay`), `spatial/` (`Quadtree`, `LassoSelector`, `StrokeCrossing`), `repository/` (`BoardRepository`), `port/` (`ImageStore`, `BoardThumbnailer`, `AppSettingsStore`, `BoardTransfer`, `FormulaStore`, `IdGenerator`) | Kotlin classes and interfaces |
| `:core:data` | Android library (Room + files) | `local/db/` (Room), `local/storage/` (`BoardFileStorage`, `ImageAssetStorage`, `ThumbnailGenerator` (ThumbnailRenderer + ThumbnailStrokeRenderer), `BoardTransferImpl` (BoardArchiveReader, BoardArchiveWriter, BoardImportService), `AppSettingsStoreImpl`, `FormulaStoreImpl.kt`), `AtomicLongIdGenerator`, `repository/BoardRepositoryImpl` | port implementations; created in `AppContainer` |
| `:core:canvas` | Android library (Compose) | `InfiniteCanvasView`, `gestures/` (`StylusButtonManager` — hover + air delete), `renderer/`, `StrokeGeometryCache`, `BoardImageCache`, `raster/` | `InfiniteCanvasView`, `LassoMode`, `BoardImageCache`, `ImageDecoder`, `computeSelectionWorldBounds` |
| `:core:designsystem` | Android library (Compose) | `presentation/theme/ui/` (`Theme`, `LibraryTheme`, `Color`, `Type`), `colors.xml`, `themes.xml`, `app_name` | `InfCanvasTheme`, `LibraryTheme`, theme resources |
| `:core:testing` | Android library | `FakeBoardRepository`, `FakeImageStore`, `FakeBoardThumbnailer`, `FakeAppSettingsStore`, `FakeBoardTransfer`, `FakeIdGenerator`, `MainDispatcherRule`, `FakeClock`, `*Fixtures` | test fixtures (only `testImplementation`/`androidTestImplementation`) |
| `:feature:home` | Android library (Compose) | `HomeScreen`, `HomeViewModel`, adaptive grid, inline search, drag selection, folder sidebar, grid size, import, export and sharing | `HomeRoute` |
| `:feature:settings` | Android library (Compose) | `SettingsScreen`, `SettingsViewModel`, global gesture switches | `SettingsRoute` |
| `:feature:board` | Android library (Compose) | `BoardScreen`, `BoardViewModel` (unified undo/redo history, crop state, settings), 5 controllers, `FormulaCollection`, `ScreenshotShare.kt`, `BoardHeaderBar`/`BoardTopBar`/`BoardBottomHud`, palette, `strings.xml` | `BoardRoute` |

`build-logic/` — an included build with the convention plugins `infcanvas.android.library`
and `infcanvas.android.compose` (compileSdk 37.1, minSdk 31, Java 11, Compose, testOptions).
Applied in all library modules (`:core:*`, `:feature:*`); `:app` stays
on the application plugin and sets its own buildType settings.

## 2. Direct project dependencies

| From | Production dependencies |
|---|---|
| `:app` | `:core:domain`, `:core:data`, `:core:designsystem`, `:feature:home`, `:feature:board`, `:feature:settings` |
| `:feature:home`, `:feature:settings` | `:core:domain`, `:core:designsystem` |
| `:feature:board` | `:core:domain`, `:core:canvas`, `:core:designsystem` |
| `:core:canvas` | `:core:domain` |
| `:core:data`, `:core:testing` | `:core:domain` via `api` |
| `:core:domain`, `:core:designsystem` | None |

`:core:canvas`, `:feature:home` and `:feature:settings` use `:core:testing` in both test source sets.
`:feature:board` uses it in unit tests only.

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
  `ScribbleGesture` (zigzag mask), `StrokeCrossing` (coverage and nearby dots), `CropRect`
  (normalized non-destructive crop), `BoardSettings` (per-board palette/brush size, persisted in the board
  file), `AppSettings` + `AppSettingsStore` (global toggles and grid size).
- **Canvas:** `InfiniteCanvasView` (StaticCanvasLayer + DynamicCanvasLayer, CanvasEffects), `CanvasGestureHandler`
  (gesture priorities matter; `internal`), `CanvasRenderState` (allocation-free buffers),
  `StrokeGeometryCache` (`internal`), `StylusButtonManager` (eraser/lasso hover cursors + air select/delete),
  `ImageGestureHandler` (image drag/resize + crop corners), `OverlayRenderer` (selection/eraser/lasso/crop overlays).
  `CanvasTool.LASSO` has three `LassoMode` values in `:core:canvas` — `FREEHAND`, `RECTANGLE`,
  `SCREENSHOT`. For cached rendering see `RasterCoordinator`, `BoardRasterCache` and
  `TileRasterCache`. For snapshots see `ScreenshotRaster.kt` and `ScreenshotShare.kt`.
- **Screens:** `BoardRoute` → `BoardViewModel` (unified undo/redo history of strokes+images+selection,
  crop state, app settings) + `BoardHistory`, `BoardSaveCoordinator` and 5 controllers (stroke/image/tool/viewport/crop); `HomeRoute` → `HomeViewModel`
  (filter, search, `BoardSortOrder`, multi-select `HomeSelection`, grid size + one-shot events
  for navigation/errors). The board order is computed by the domain: `sortedForDisplay(BoardSortOrder)`.

## 5. Storage contracts

### 5.1 Board format (file)

[BoardFileStorage.kt](../../core/data/src/main/java/com/infinitecanvas/board/data/local/storage/BoardFileStorage.kt)
writes `filesDir/boards/board_<id>.bin` via `DataOutputStream` (big-endian).
Keep `writePayload` and `readPayloadStrict` in sync. Bump `FORMAT_VERSION` for layout changes.

| Record | Fields in write order |
|---|---|
| Header | `Int` magic 0x49434231 (ICB1), `Int` version 2 |
| Viewport | `Double` offsetX, offsetY, scale |
| Strokes | `Int` count, then each stroke |
| Stroke | `Long` id, `Int` brush code, `Int` ARGB, `Float` baseSize, `Float` opacity, bounds, `Int` point count, then each point |
| Point | `Double` x, `Double` y, `Float` pressure, `Long` timestampMs |
| Images | `Int` count, then each image |
| Image | `Long` id, `writeUTF` fileName, bounds, `Int` zIndex, `Boolean` isPinned, four `Float` crop coordinates (minU, minV, maxU, maxV) |
| Settings | `Int` palette count, one `Int` ARGB per color, `Float` brushSize |

Both bounds records contain four `Double` values (minX, minY, maxX, maxY).
The decoder clamps counts to 0–1,000,000 strokes, 0–1,000,000 points **per stroke**,
0–10,000 images and 0–10 colors. An empty palette restores `BoardSettings.DEFAULT_PALETTE`.
Brush size is clamped to 4–32.

The brush type is written as a stable code, **not `ordinal`**: `CODE_BALLPOINT = 0`,
`CODE_HIGHLIGHTER = 3` (`brushTypeCode`/`brushTypeFromCode`). The `BrushType` constants may be
reordered, the codes may not; an unknown code reads as `BALLPOINT` (old boards keep their strokes).
Code 3 stays reserved for the highlighter so old boards need no migration.

A missing or zero-length local file, bad magic or unsupported version yields an empty board.
For a nonempty file truncated during decoding, `EOFException` propagates. Import uses
`readPayloadStrict` and rejects bad magic or version. See also §5.5.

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

`AppSettingsStoreImpl` stores `scribbleEraseEnabled` and `airSelectDeleteEnabled` (both
default to true) and the nullable `boardGrid` in `infcanvas_settings`. The settings screen
opened from Home controls the flags via `SettingsViewModel`. The grid menu saves the column count in `board_grid_columns`.
`BoardGridSize.fromColumns` maps 2, 3 or 4 to a size. Missing or unknown values let
`BoardsGridPane` choose by width. Per-board brush settings are described in §5.1.

### 5.4 Home ordering: `sortedForDisplay` (domain, not SQL)

`List<BoardSummary>.sortedForDisplay(BoardSortOrder)` (`core/domain/model/BoardModels.kt`).
Sorting happens in memory, not in SQL: the board count is small, and one rule is easier to unit-test
without Robolectric. Pinned boards are **always** first under any order — a priority on top of the
chosen order, not a separate mode; inside each group the chosen `BoardSortOrder` applies. Pinning does
not touch `updated_at`.

`BoardSortOrder` is a **presentation** enum: its constant order is not part of the DB/binary contract,
so reordering it is safe — unlike `[BrushType]` (stable codes, see 5.1). Folders have their own
`sortedForDisplay()` (no order argument, in `Folder.kt`).

### 5.5 Exchange and formula collection

- `BoardTransfer` handles one `.infcanvas` ZIP archive per board. Container version 1 and
  board payload version 2 are independent. `BoardArchiveWriter` writes `manifest.json`,
  `board.bin` and assets under `images/`. `BoardArchiveReader` limits the manifest to
  64 KiB, payload to 64 MiB and each image to 32 MiB. `BoardImportService` handles
  strict decoding, title conflicts and asset persistence.
- `FormulaCollection` sends selected strokes and an optional LaTeX label to `FormulaStore`.
  `createFormulaStore` uses `noBackupFilesDir/formulas` with one JSON file per sample.
  Export the collection separately as JSONL. The board archive does not contain it.
  See the [handwriting roadmap](HANDWRITING_ROADMAP.md) for annotation and evaluation.

## 6. Verification and related guides

Run from the repository root in PowerShell.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check-module-boundaries.ps1
.\scripts\gradle-issues.ps1 buildHealth
```

For a full classpath listing use `.\scripts\gradle-issues.ps1 -Task @(':app:dependencies', '--configuration', 'debugCompileClasspath')`
and read the resulting log in `build/logs/`.

- [Extension procedures](../skills/android-module/SKILL.md)
- [App style](APP_STYLE.md)
- [Tests and device scenarios](TESTING.md)
- [Profiling](../skills/android-profiler/SKILL.md)
