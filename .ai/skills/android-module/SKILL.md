---
name: android-module
description: "Use when adding or changing code in the InfCanvas Android project: a new brush, canvas tool, board object type, file-format change, new module, or wiring a port — maps every feature to the exact modules and files to touch, plus the invariants that break silently (file format, stable type codes, gestures priority)."
---

# InfCanvas: working with modules and features

Read [the rules](../../AGENTS.md), [module map](../../docs/PROJECT_MAP.md) and
[test guide](../../docs/TESTING.md). For UI changes use [the style guide](../../docs/APP_STYLE.md).

## 0. First determine the layer

| What you're changing | Module | Check |
|---|---|---|
| Rule/model/geometry | `:core:domain` | test in `core/domain/src/test`; `android.*`/`androidx.*` (except `Uri`/`File` in `port`) forbidden |
| Storage/DB/file/preview | `:core:data` | test in `core/data/src/test` (Robolectric) |
| Gestures/rendering/canvas caches | `:core:canvas` | unit in `core/canvas/src/test`, gestures — `core/canvas/src/androidTest` |
| Screen state/UI | `:feature:board` or `:feature:home` | unit in `feature/<screen>/src/test`, UI — androidTest there too |
| Theme/shared strings | `:core:designsystem` | — |
| Fixtures/fakes | `:core:testing` | — |
| Wiring implementations | `:app/.../board/AppContainer.kt` | — |

If a feature needs to get data into the ViewModel, and it only knows `BoardRepository`,
**don't drag `core:data` in there** — add a method/port in `:core:domain`.

## 1. New brush (`BrushType`)

Order doesn't matter: the brush type is written to the board file with a **stable code** (`brushTypeCode`
in `BoardFileStorage`), not `ordinal`. Codes must not be changed.

1. `core/domain/.../model/Brush.kt` — new type in the enum; branch in `Brush.calculateWidth`.
2. `core/data/.../storage/BoardFileStorage.kt` — new stable type code +
   mapping in `brushTypeFromCode` (unknown code is read as `BALLPOINT`);
   if the layout changes — `FORMAT_VERSION++` and an explicit compatibility reset in the KDoc;
   update the `BoardFileStorageTest` fixtures.
3. `core/domain/.../model/Stroke.kt` — `visualWidth` multiplier in `Stroke.create` (`bounds` padding).
4. `core/domain/.../spatial/Quadtree.kt` — `isStrokeHitByCircle` (half-width for the eraser).
5. `core/canvas/.../geometry/StrokeGeometryBuilder.kt` — `buildGeometry` and all places with width
   (width is taken only via `Brush.calculateWidth`, don't duplicate the formula).
6. `core/canvas/.../renderer/CanvasRenderer.kt` — how to draw (Stroke/Fill/own layers).
7. `feature/board/.../controller/BoardToolController.kt` — `selectBrushType` (default opacity).
8. `feature/board/.../hud/BoardTopBar.kt` — chip in `BrushSelector`.
9. `feature/board/src/main/res/values/strings.xml` — label `brush_*`.
10. `core/data/.../storage/ThumbnailStrokeRenderer.kt` — how the brush looks in the preview (if different).

**Test:** `BrushCalculateWidthTest` / `BuildGeometryTest` (+ new type), round-trip test in
`BoardFileStorageTest` for the new type code.

## 2. New tool (`CanvasTool`)

1. For a new top-level tool, extend `core/domain/.../model/CanvasTool.kt`. For a lasso
   variant, start with `LassoMode` in `:core:canvas`, `LassoGestureHandler` and `LassoMenu`.
   Review the additive selection setting and `BoardTopBarTest`.
2. `core/canvas/.../CanvasGestureHandler.kt` — place in the priorities (`detectCanvasGestures`)
   **and** a separate `handleXxx` following the pattern of `handleLassoGesture`.
3. `core/canvas/.../gestures/CanvasGestures.kt` — low-level helpers (point accumulation, hit-test).
4. `feature/board/.../controller/BoardToolController.kt` — `selectXxx()` + `onClearSelectionRequested`.
5. HUD: `hud/BoardTopBar.kt` or `hud/BoardBottomHud.kt`.
6. Rendering: a new file in `core/canvas/.../renderer/` + a call in `InfiniteCanvasView` **in the correct layer**.
7. Frame state buffers — in `renderer/CanvasRenderState.kt` (otherwise allocations in draw).

**Don't forget:** the tool must not intercept gestures when another is active; the gesture reads
state through lambda providers (`activeTool()`, `viewportState()`), not from the composition.

## 3. New object type (shapes, text, stickers) — the most expensive

1. **Model** — `core/domain/model/` + field in `BoardDocument`/`BoardModels`.
2. **Format** — `core/data/.../BoardFileStorage.kt`: new fields at the end, `FORMAT_VERSION++`,
   `writeInt(count)` before the list (as for `strokes`/`images`), then follow §4 for compatibility and import tests.
3. **Repository** — `core/domain/repository/BoardRepository.kt` + `core/data/repository/BoardRepositoryImpl.kt`.
4. **State** — a new `XxxController` in `feature/board/.../controller/` following the pattern of
   `BoardImageController` (StateFlow + mutations + `onContentChanged()`); register
   in `BoardViewModel` and expose its state.
5. **Rendering** — `core/canvas/.../renderer/`; layer order in `InfiniteCanvasView`.
6. **Hit-test/gestures** — `gestures/ImageGestureHandler.kt` as a reference (corners, body, priority).
7. **Selection** — mutual exclusion via `onSelectionActivated`.
8. **Undo** — unified history: `BoardViewModel` records `BoardSnapshot(strokes, images,
   selectedStrokeIds, selectionContour)` via `onBeforeMutation()`; an object type must restore into the snapshot from
   `applySnapshot` to be undoable.
9. **Preview** — `core/data/.../ThumbnailGenerator.kt`.
10. **File size** — `BoardSaveCoordinator` debounces autosave by 1.5 s after changes. Keep heavy objects in separate files.

## 4. Format change (`BoardFileStorage`)

The full layout and the stable type codes are spelled out in `.ai/docs/PROJECT_MAP.md` section 5.1 — work
from there, this section is only the procedure.

- Version only upward; currently `FORMAT_VERSION = 2` and backward compatibility has been removed:
  reading a different version yields an empty board. Changing the layout — bump the version and describe
  the decision in the KDoc/PR. Current order: `magic, version, viewport, strokes, images, settings`;
  each image also carries `cropRect`.
- No `ordinal` in the file: only stable type codes (`brushTypeCode`). `CODE_BALLPOINT = 0`,
  `CODE_HIGHLIGHTER = 3`; an unknown code reads as `BALLPOINT`. `BrushType` may be reordered, the codes
  may not — code 3 stays reserved for the highlighter so old boards need no migration.
- File replacement (planned, not implemented yet): `tmp → fsync → ATOMIC_MOVE`.
  Today `writeBoardPayload` writes a `.tmp` and then does `delete()` + `renameTo()`, checking neither.
- A read error **must not** silently turn into an empty canvas (autosave will overwrite the board).
  Bad MAGIC/version already yields an empty board by design; a truncated file raises `EOFException` on
  purpose. See `.ai/docs/PROJECT_MAP.md` section 5.1 for the strict-import path.
- Test round-trip, bad magic/version and truncation in `BoardFileStorageTest`. Cover the
  strict archive path in `BoardTransferImplTest`. Container and payload versions are independent.

## 5. New global setting / feature toggle

App-global toggles (e.g. scribble-erase, air select/delete) are **not** part of the board file:

1. `core/domain/.../model/AppSettings.kt` — add a `Boolean` (with a default).
2. `core/domain/.../port/AppSettingsStore.kt` — setter (suspend).
3. `core/data/.../storage/AppSettingsStoreImpl.kt` — read/write SharedPreferences + update the
   `MutableStateFlow`; expose via `createAppSettingsStore` (already called in `AppContainer`).
4. `feature/home/.../dialog/SettingsDialog.kt` + `HomeViewModel` — switch + setter.
5. Feature side: `BoardViewModel` already collects `settingsStore.settings`; read a flag through a
   provider (e.g. `{ appSettings.value.foo }`) or expose a `StateFlow`.
6. Tests: use `FakeAppSettingsStore` from `:core:testing`.

Do not confuse this with `BoardSettings` (per-board palette/brush size, persisted in the board file).

## 6. Build/boundaries

- New module: `settings.gradle.kts` → `plugins { id("infcanvas.android.library") }`
  (or `id("infcanvas.android.compose")` for Compose) → `android { namespace = ... }` →
  dependencies → add the module to `scripts/check-module-boundaries.ps1`.
  compileSdk/minSdk/Java/testOptions come from `build-logic/`, don't duplicate.
- Dependency on another module — `implementation`; `api` only if the module's type appears
  in the public signature.
- After changes: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check-module-boundaries.ps1`;
  `.\scripts\gradle-issues.ps1 testDebugUnitTest`. If needed, also run `buildHealth` and `connectedDebugAndroidTest`.

## 7. Checklist before finishing

- [ ] New code is in the correct module, boundaries are not violated.
- [ ] Test in the module of the changed code, and it failed before the fix.
- [ ] Format/type codes are not broken (or compatibility is deliberately reset in the KDoc + PR).
- [ ] New strings — in `strings.xml`, constants — in one place.
- [ ] Gesture behavior doesn't conflict (lasso/eraser/photo/crop/air-hover).
- [ ] Undoable mutations record history via `onBeforeMutation()` and are restored in `applySnapshot`.
- [ ] Global feature toggles go through `AppSettingsStore` (not hardcoded).
- [ ] `.ai/docs/PROJECT_MAP.md`/`.ai/docs/TESTING.md` updated if the structure changed.
