# TESTING.md — how InfCanvas is tested

## Stack

- JUnit 4.13, `kotlinx-coroutines-test` (`runTest`, `advanceTimeBy`/`advanceUntilIdle`),
  MockK (only for ports/framework classes), Truth (in `core:*`),
  Robolectric 4.18 (`@Config(sdk = [31])` in `core:data`, `[34]` in `core:canvas`),
  Compose UI Test (androidTest in `:core:canvas`, `:feature:home`, `:feature:settings`, `:feature:board`, `:app`).
- Coverage: Kover is wired into `:app`, `:core:data`, `:core:canvas`, `:feature:board`,
  `:feature:home`, `:feature:settings` (not in `:core:domain`).
- Robolectric requires `testOptions.unitTests.isIncludeAndroidResources = true`
  (enabled by the convention plugin for all libraries).

## Where the tests live

| Module | Path | Type | Dependencies |
|---|---|---|---|
| `:core:domain` | `core/domain/src/test/java/.../domain/**` | JVM, no Robolectric | JUnit + Truth |
| `:core:data` | `core/data/src/test/java/.../data/**` | JVM + **Robolectric** | `bundles.unitTest` |
| `:core:canvas` | `core/canvas/src/test/java/.../canvas/**` | JVM + **Robolectric** | `bundles.unitTest` + `:core:testing` |
| `:core:canvas` | `core/canvas/src/androidTest/java/.../canvas/**` | device/emulator | Compose UI Test + `:core:testing` |
| `:core:designsystem` | `core/designsystem/src/test` | JVM | JUnit, `LibraryThemeTest` |
| `:core:testing` | `core/testing/src/test` | JVM | JUnit, `FakeAppSettingsStoreTest` |
| `:feature:board` | `feature/board/src/androidTest` | device/emulator | Compose UI Test |
| `:feature:board` | `feature/board/src/test/java/.../board/**` | JVM | `bundles.unitTest` + `:core:testing` |
| `:feature:home` | `feature/home/src/test/java/.../home/**` | JVM | `bundles.unitTest` + `:core:testing` |
| `:feature:home` | `feature/home/src/androidTest/java/.../home/**` | device/emulator | Compose UI Test + `:core:testing` |
| `:feature:settings` | `feature/settings/src/test`, `feature/settings/src/androidTest` | JVM and device | JUnit, Compose UI Test, `:core:testing` |
| `:app` | `app/src/test`, `app/src/androidTest` | smoke | `bundles.unitTest` / Compose UI Test |

Fixtures: `core/testing/src/main/java/.../testing/` (`FakeBoardRepository`, `FakeImageStore`,
`FakeBoardThumbnailer`, `FakeAppSettingsStore`, `FakeBoardTransfer`, `FakeIdGenerator`, `MainDispatcherRule`, `FakeClock`, `*Fixtures`);
`core/data/src/test/.../data/testing/TestData.kt` — domain objects for data tests.
`BoardViewModel`/`HomeViewModel` now require an `AppSettingsStore`; pass `FakeAppSettingsStore()`.

## Commands

Run from the repository root in PowerShell. See [the Gradle setup](../AGENTS.md) for
sandbox paths. [gradle-issues.ps1](../../scripts/gradle-issues.ps1) returns Gradle's exit
code, prints problems and saves the full log in `build/logs/`. Pass options as an explicit
`-Task` array so PowerShell forwards them to Gradle.

```powershell
# All local unit tests, then a single module or class
.\scripts\gradle-issues.ps1 testDebugUnitTest
.\scripts\gradle-issues.ps1 :feature:home:testDebugUnitTest
.\scripts\gradle-issues.ps1 -Task @(':core:data:testDebugUnitTest', '--tests', '*BoardFileStorageTest')

# Static checks
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check-module-boundaries.ps1
.\scripts\gradle-issues.ps1 -Task @('lintDebug', 'buildHealth')

# Device or emulator
adb devices
.\scripts\gradle-issues.ps1 connectedDebugAndroidTest
.\scripts\gradle-issues.ps1 :feature:board:connectedDebugAndroidTest

# Coverage example
.\scripts\gradle-issues.ps1 :core:canvas:koverHtmlReportDebug
```

Unit reports are under `<module>/build/reports/tests/testDebugUnitTest/` and device
reports under `<module>/build/reports/androidTests/connected/`. In [CI](../../.github/workflows/ci.yml)
the instrumented job runs on a schedule or manual dispatch using an API 34 tablet
emulator with system animations disabled. A passing unit job says nothing about device tests.

## Opt-in device tests

The default debug package is `com.infinitecanvas.board`. The following tests check the
package with `assumeTrue` and can be **skipped** on a normal run. Enable one sandbox at a time.

- `FormulaDeviceTest` requires `-PformulaSandbox=true`. Install the two APKs once and run
  the methods in separate instrumentation invocations on the same device. Keep the app
  cache intact between runs. Check that each invocation executes one test without skips.

```powershell
.\scripts\gradle-issues.ps1 -Task @(':app:installDebug', ':app:installDebugAndroidTest', '-PformulaSandbox=true')
$runner = 'com.infinitecanvas.board.formulas.test/androidx.test.runner.AndroidJUnitRunner'
adb shell am instrument -w -e class 'com.infinitecanvas.board.FormulaDeviceTest#writeSamples' $runner
adb shell am instrument -w -e class 'com.infinitecanvas.board.FormulaDeviceTest#reopenSamples' $runner
```

- `BoardProfileTest` requires `-PprofileBoards=true` and an approved `1.infcanvas` or
  `2.infcanvas` export on the device. See [the profiling procedure](../skills/android-profiler/SKILL.md).

## Formula scripts

From the repository root with Node.js 24.12 or newer, run `node --test scripts/formula*.test.mjs`.
These tests cover validation, dataset splitting, matching and evaluation. See
[the roadmap](HANDWRITING_ROADMAP.md) for commands using a real collection.

## Performance and memory checks (device, not CI)

Unit/instrumented tests do not cover frame time, memory growth or leaks. When a change touches a
hot path (canvas draw, `BoardRasterCache`, gestures, board format parse) or fixes a leak/ANR,
measure on a device **before and after**:

```bat
:: build + install the debug app (applicationId com.infinitecanvas.board)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-issues.ps1 :app:installDebug
```

Then follow `.ai/skills/android-profiler/SKILL.md` (skill `android-profiler`):
`adb shell dumpsys gfxinfo <pkg> reset|…` for `Janky frames` percentiles,
`adb shell dumpsys meminfo <pkg>` for `TOTAL PSS` / `Java Heap`, `am profile start|stop` and Perfetto for CPU/system traces.

Rules: write artifacts (`.hprof`, `.trace`, `.perfetto-trace`) under `build/` or delete them —
never commit them; put the before/after numbers in the PR description; a profiler run does not
replace the unit test required for production code.

## What is tested with what (a guide)

- **File format** → `core/data` `BoardFileStorageTest`: round-trip, corrupted magic,
  truncated file, garbage counters (no OOM). When changing the format/`BrushType`,
  update the test in the same commit.
- **Repository** → `BoardRepositoryImplTest`: in-memory Room + real `BoardFileStorage`,
  `ImageStore` via MockK. Checks the "file → Room" order, `thumbnailPath = null` (COALESCE),
  preserving boards when deleting folders, preserving the `setBoardPinned` flag.
- **DAO/mapping** → `BoardDaoTest` (including `setBoardPinned` not moving `updated_at`),
  `EntityMappingTest` (including `isPinned` in `BoardEntity.toDomain()`), using in-memory Room for the DAO and plain values for mapping.
- **Exchange and settings** → `BoardTransferImplTest`, `AppSettingsStoreGridTest`,
  `BoardGridSizeTest` and `FakeAppSettingsStoreTest`. `SettingsViewModelTest` and `SettingsRouteTest` cover the switches.
  `InfraInstrumentedSmokeTest` checks navigation from Home and back.
- **Formulas** → `FormulaStoreTest` in both `:core:domain` and `:core:data`,
  `FormulaCollectionTest` in `:feature:board`.
- **Image import** → `ImageAssetStorageTest` (Robolectric, real files).
- **Preview** → `ThumbnailGeneratorTest` (`@GraphicsMode(NATIVE)`, checks the webp header and dimensions).
- **Domain (pure logic)** → `StrokeTest`, `WorldBoundsTest`, `ViewportStateTest`, `BoardImageTest`,
  `QuadtreeTest`, `LassoSelectorTest`, `BrushCalculateWidthTest`, `StrokeCrossingTest` and
  `HandwritingScribbleTest` (zigzag recognition and coverage), `CropRectTest`
  (`composed`), as well as `BoardSortOrderTest` / `FolderSortingTest`
  (`sortedForDisplay`: pinned always first, then the chosen order).
  **New geometry/sorting rules go here, without mocks.**
- **Screen state** → `feature:board` `BoardViewModelTest` (debounce via virtual time,
  double flush, NonCancellable), `BoardViewModelHistoryTest` (unified undo/redo: stroke commit,
  eraser session = one step, lasso selection, image deletion restore), `BoardStrokeControllerSelectionBoundsTest`
  (bounds index invalidation), `BoardStrokeControllerScribbleEraseTest` (flag on/off, single vs zigzag),
  `BoardToolControllerTest` (palette max 10 / eviction, brush size snap 4..32, per-board settings);
  `feature:home` `HomeViewModelTest` (filter/search, sorting, pin, mutually exclusive multi-select
  of boards and folders, batch move/pin/delete).
- **Gestures/canvas** → `core:canvas` unit (`src/test/.../canvas/**`: `EraseAtScreenPositionTest`,
  `ImageCropCornerTest`, `ImageGestureHandlerEvaluateHitTest`, `StylusButtonManagerTest`,
  `StrokeGeometryCacheTest`, `BuildGeometryTest`, …) + instrumented
  (`CanvasGestureIntegrationTest`, `InfiniteCanvasViewTest`, `TilePlanTimingTest`).
  For raster and selection changes include `TileRasterCacheTest`, `BoardRasterCacheTest`,
  `ScreenshotRasterTest` and `SelectionContourTest`.
- **Board UI** → `BoardTopBarTest` checks brush and eraser menus, lasso modes,
  additive selection and the PNG share intent.
- **Home UI** → `HomeScreenTest` covers search, folders, grid size, overflow, sharing and
  drag selection. `BoardGridMotionTest` covers transitions and reordering.
  `SelectionOutlineTest` covers the card outline. See [APP_STYLE.md](APP_STYLE.md)
  for manual checks across widths and themes.

## Rules for new tests

1. Fakes — for ports; Room and the file format — real only (in-memory / tmp directory).
2. Don't mock `ViewportState`/`Stroke` — they are pure value objects, mocks hide broken formulas.
3. The test must fail if the behavior is broken (first make sure it's red).
4. No `Thread.sleep`; time — via `TestDispatcher`/`FakeClock`.
5. Local tests that need real Android behavior (`Uri`/`Bitmap`/`Context`) belong in `:core:data` and `:core:canvas` (Robolectric).
6. Shared fixtures — in `:core:testing`, don't duplicate them in `test` and `androidTest`.
