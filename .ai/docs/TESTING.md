# TESTING.md — how InfCanvas is tested

## Stack

- JUnit 4.13, `kotlinx-coroutines-test` (`runTest`, `advanceTimeBy`/`advanceUntilIdle`),
  MockK (only for ports/framework classes), Truth (in `core:*`),
  Robolectric 4.18 (`@Config(sdk = [31])` in `core:data`, `[34]` in `core:canvas`),
  Compose UI Test (androidTest in `:core:canvas`, `:feature:home`, `:app`).
- Coverage: Kover is wired into `:app`, `:core:data`, `:core:canvas`, `:feature:board`,
  `:feature:home` (not in `:core:domain`).
- Robolectric requires `testOptions.unitTests.isIncludeAndroidResources = true`
  (enabled by the convention plugin for all libraries).

## Where the tests live

| Module | Path | Type | Dependencies |
|---|---|---|---|
| `:core:domain` | `core/domain/src/test/java/.../domain/**` | JVM, no Robolectric | JUnit + Truth |
| `:core:data` | `core/data/src/test/java/.../data/**` | JVM + **Robolectric** | `bundles.unitTest` |
| `:core:canvas` | `core/canvas/src/test/java/.../canvas/**` | JVM + **Robolectric** | `bundles.unitTest` + `:core:testing` |
| `:core:canvas` | `core/canvas/src/androidTest/java/.../canvas/**` | device/emulator | Compose UI Test + `:core:testing` |
| `:feature:board` | `feature/board/src/test/java/.../board/**` | JVM | `bundles.unitTest` + `:core:testing` |
| `:feature:home` | `feature/home/src/test/java/.../home/**` | JVM | `bundles.unitTest` + `:core:testing` |
| `:feature:home` | `feature/home/src/androidTest/java/.../home/**` | device/emulator | Compose UI Test + `:core:testing` |
| `:app` | `app/src/test`, `app/src/androidTest` | smoke | `bundles.unitTest` / Compose UI Test |

Fixtures: `core/testing/src/main/java/.../testing/` (`FakeBoardRepository`, `FakeImageStore`,
`FakeBoardThumbnailer`, `FakeAppSettingsStore`, `MainDispatcherRule`, `FakeClock`, `*Fixtures`);
`core/data/src/test/.../data/testing/TestData.kt` — domain objects for data tests.
`BoardViewModel`/`HomeViewModel` now require an `AppSettingsStore`; pass `FakeAppSettingsStore()`.

## Commands

```bat
:: all unit tests (all modules, no device needed)
.\gradlew.bat testDebugUnitTest

:: a specific module
.\gradlew.bat :core:domain:testDebugUnitTest
.\gradlew.bat :core:data:testDebugUnitTest
.\gradlew.bat :core:canvas:testDebugUnitTest
.\gradlew.bat :feature:board:testDebugUnitTest
.\gradlew.bat :feature:home:testDebugUnitTest
.\gradlew.bat :app:testDebugUnitTest

:: a specific class/method
.\gradlew.bat :core:data:testDebugUnitTest --tests "*BoardFileStorageTest"
.\gradlew.bat :feature:board:testDebugUnitTest --tests "*BoardViewModelTest"

:: instrumented (requires a device/emulator; adb devices must see the device)
.\gradlew.bat connectedDebugAndroidTest
:: only one module
.\gradlew.bat :core:canvas:connectedDebugAndroidTest

:: reports
:: app:      app/build/reports/tests/testDebugUnitTest/index.html
:: core:*:   core/<module>/build/reports/tests/testDebugUnitTest/index.html
:: feature:*:feature/<module>/build/reports/tests/testDebugUnitTest/index.html
:: androidTest: <module>/build/reports/androidTests/connected/debug/index.html

:: coverage (where Kover is wired in)
.\gradlew.bat :app:koverHtmlReportDebug
.\gradlew.bat :core:canvas:koverHtmlReportDebug
```

Before running, make sure Gradle can write to `~/.gradle/wrapper/dists`
(otherwise `FileNotFoundException ... .lck` — a sandbox limitation, not a project one).

## Compact run for agents

`scripts/gradle-issues.ps1` runs Gradle and prints only problems (`e:` errors,
failed tasks, test failures, lint summary, `What went wrong`), and puts the full log
in `build/logs/`. The return code matches Gradle's.

```bat
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-issues.ps1 testDebugUnitTest
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-issues.ps1 :core:canvas:testDebugUnitTest
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-issues.ps1 lintDebug
```

Multiple tasks: in PowerShell 7 (`pwsh`) — `scripts/gradle-issues.ps1 lintDebug buildHealth`;
in PowerShell 5.1 only one argument is passed via `-File`, so use `pwsh` or `-Command`.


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
`adb shell dumpsys meminfo <pkg>` for `TOTAL PSS` / `Java Heap`, `adb logcat -s LeakCanary` for
leak traces, `am profile start|stop` and Perfetto for CPU/system traces.

Rules: write artifacts (`.hprof`, `.trace`, `.perfetto-trace`) under `build/` or delete them —
never commit them; put the before/after numbers in the PR description; a profiler run does not
replace the unit test required for production code.

## What is tested with what (a guide)

- **File format** → `core/data` `BoardFileStorageTest`: round-trip, corrupted magic,
  truncated file, garbage counters (no OOM). When changing the format/`BrushType`,
  update the test in the same commit.
- **Repository** → `BoardRepositoryImplTest`: in-memory Room + real `BoardFileStorage`,
  `ImageStore` via MockK. Checks the "file → Room" order, `thumbnailPath = null` (COALESCE),
  the `deleteFolder` cascade, preserving the `setBoardPinned` flag.
- **DAO/mapping** → `BoardDaoTest` (including `setBoardPinned` not moving `updated_at`),
  `EntityMappingTest` (including `isPinned` in `BoardEntity.toDomain()`), both on in-memory Room.
- **Image import** → `ImageAssetStorageTest` (Robolectric, real files).
- **Preview** → `ThumbnailGeneratorTest` (`@GraphicsMode(NATIVE)`, checks the webp header and dimensions).
- **Domain (pure logic)** → `StrokeTest`, `WorldBoundsTest`, `ViewportStateTest`, `BoardImageTest`,
  `QuadtreeTest`, `LassoSelectorTest`, `BrushCalculateWidthTest`, `StrokeCrossingTest`
  (scribble-erase: ≥2 proper crossings, endpoint touch and self excluded), `CropRectTest`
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
  (`CanvasGestureIntegrationTest`, `InfiniteCanvasViewTest`).
- **Home UI** → `feature:home` instrumented `HomeScreenTest` (empty states).

## Rules for new tests

1. Fakes — for ports; Room and the file format — real only (in-memory / tmp directory).
2. Don't mock `ViewportState`/`Stroke` — they are pure value objects, mocks hide broken formulas.
3. The test must fail if the behavior is broken (first make sure it's red).
4. No `Thread.sleep`; time — via `TestDispatcher`/`FakeClock`.
5. Tests that require `Uri`/`Bitmap`/`Context` — only in `:core:data` and `:core:canvas` (Robolectric).
6. Shared fixtures — in `:core:testing`, don't duplicate them in `test` and `androidTest`.