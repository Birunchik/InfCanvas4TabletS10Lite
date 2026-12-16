---
name: android-profiler
description: Профилирование производительности, памяти, CPU, FPS и утечек памяти (LeakCanary) в Android-приложении с использованием dsh-android и ADB/Perfetto CLI.
---

# Android Performance & Memory Profiler

Используй этот навык для диагностики утечек памяти, зависаний (ANR/jank), высокого потребления CPU/RAM и проверки производительности до и после внесения изменений в код.

## Привязка к InfCanvas

- Основной пакет — `com.infinitecanvas.board`. Для `BoardProfileTest` используется
  `com.infinitecanvas.board.profiling`. Указывай фактический пакет в командах ADB.
- **Сборка и установка debug-сборки:**
  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-issues.ps1 :app:installDebug
  ```
  (лог печатается только ошибками; полный — в `build/logs/`). Не запускай `gradlew` напрямую:
  в песочнице он падает на lock-файле wrapper'а — см. `.ai/AGENTS.md`, правило «Gradle».
- **Под «dsh-android» ниже понимай инструменты сессии** `android_*`: `android_screenshot`,
  `android_find_text`/`android_ui_tree` (что на экране), `android_interact`/`android_tap_*`
  (нагрузка экрана), `android_logs`, `android_meminfo`, `android_backtrace`,
  `android_processes`, `android_devices`.
- **Горячие точки, которые профилируем в первую очередь:** `InfiniteCanvasView` и
  `renderer/*` (фаза draw без аллокаций), `BoardRasterCache` (LOD и растр), `Quadtree`
  (hit-test), парсинг/запись `BoardFileStorage`, `ThumbnailGenerator`.
- **Артефакты** (`*.hprof`, `*.trace`, `*.perfetto-trace`) клади в `build/profiling/`
  (`build/` в `.gitignore`) — в репозиторий они не попадают.

---

## Воспроизведение доски в отдельном пакете

[BoardProfileTest](../../../app/src/androidTest/java/com/infinitecanvas/board/BoardProfileTest.kt)
импортирует копию экспорта с устройства. Используй только разрешённый пользователем
файл `/sdcard/Download/1.infcanvas` или `/sdcard/Download/2.infcanvas`. Значение
`exportNumber` должно совпадать с именем файла без расширения. Пример для первого файла
из корня проекта в PowerShell при подключённом устройстве.

```powershell
.\scripts\gradle-issues.ps1 -Task @(
    ':app:connectedDebugAndroidTest',
    '-PprofileBoards=true',
    '-Pandroid.testInstrumentationRunnerArguments.class=com.infinitecanvas.board.BoardProfileTest',
    '-Pandroid.testInstrumentationRunnerArguments.exportNumber=1',
    '-Pandroid.testInstrumentationRunnerArguments.cycles=0'
)
```

При `cycles=0` тест проверяет лассо и перемещение. Для масштабирования задай положительное
число циклов. Аргументы `photos`, `opens` и `settleMs` задают число синтетических снимков,
повторных открытий и задержку замера после закрытия. Память сравнивай отдельно от
прогона с `traceZoom=1`. Проверь в отчёте, что `replay` действительно выполнился.

## Общий рабочий процесс (Workflow)

Команды ниже рассчитаны на Bash. Замени `<PACKAGE_NAME>` на имя установленного пакета.
Если `dsh-android` недоступен, воспроизведи сценарий на устройстве или через ADB.

1. **Определи пакет приложения:** Если имя пакета неизвестно, найди `applicationId` в `build.gradle` / `build.gradle.kts` или посмотри активное окно:
   ```bash
   adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'
   ```
2. **Воспроизведи сценарий через `dsh-android`:**
   - Используй инструменты плагина `dsh-android` (тапы, свайпы, ввод текста, навигация по экранам), чтобы нагрузить целевой экран или воспроизвести утечку (например, открыть и закрыть экран 3–5 раз).
3. **Собери метрики через ADB CLI** (инструкции ниже).
4. **Проанализируй вывод и сопоставь с кодом** в проекте.

---

## 1. Поиск утечек памяти (LeakCanary)

В текущей конфигурации LeakCanary не подключён. Если его добавили в debug-сборку, он выводит полный граф утечки в Logcat.

1. Очисти буфер логов перед тестом:
   ```bash
   adb logcat -c
   ```
2. С помощью `dsh-android` перейди на проверяемый экран и вернись назад (повтори 2–3 раза), затем подожди 5–10 секунд.
3. Проверь логи LeakCanary:
   ```bash
   adb logcat -d -s LeakCanary
   ```
4. Если обнаружена утечка (`┬───` / `LEAK`), проанализируй цепочку ссылок (`GC Root` -> удерживаемый объект) и исправь ссылку в коде (например, отписка в `onDestroyView`, отмена корутин, очистка коллбэков).

---

## 2. Анализ потребления памяти и Heap Dump

### Быстрый срез памяти (Java/Kotlin Heap, Native, Graphics)
```bash
adb shell dumpsys meminfo <PACKAGE_NAME>
```
**На что смотреть:**
- `Java Heap` и `Native Heap` — не растут ли бесконечно при повторном открытии экранов.
- `Views` и `Activities` в разделе `Objects` — если экран закрыт, а счётчик `Activities` больше ожидаемого, проверь цепочку удержания объектов в дампе памяти.

### Снятие полного дампа памяти (`.hprof`)
Для дампов и трассировок сначала создай каталог `mkdir -p build/profiling` из корня проекта.
```bash
adb shell am dumpheap <PACKAGE_NAME> /data/local/tmp/heap.hprof
sleep 3
adb pull /data/local/tmp/heap.hprof build/profiling/heap.hprof
adb shell rm /data/local/tmp/heap.hprof
# Конвертация в стандартный формат HPROF (если установлен Android SDK platform-tools):
hprof-conv build/profiling/heap.hprof build/profiling/heap_converted.hprof
```

---

## 3. CPU Hotspots и зависания (Method Tracing / Callstack)

### Запись трассировки методов (аналог Java/Kotlin Method Recording)
1. Запусти профилирование перед действием:
   ```bash
   adb shell am profile start <PACKAGE_NAME> /data/local/tmp/cpu.trace
   ```
2. Выполни тяжёлую операцию или скролл через `dsh-android`.
3. Останови запись и скачай файл:
   ```bash
   adb shell am profile stop <PACKAGE_NAME>
   adb pull /data/local/tmp/cpu.trace build/profiling/cpu.trace
   adb shell rm /data/local/tmp/cpu.trace
   ```

### Снятие текущего стека потоков (если UI завис / ANR)
Используй инструмент `android_backtrace` из `dsh-android` или команду:
```bash
adb shell debuggerd -b $(adb shell pidof <PACKAGE_NAME>)
```
Проверь поток `main` на наличие тяжёлых операций (I/O, парсинг JSON, работа с БД, блокировки).

---

## 4. Отрисовка UI, FPS и лаги (Jank / Live Telemetry)

Для проверки плавности скролла и анимаций (аналог View Live Telemetry):

1. Сбрось статистику кадров для приложения:
   ```bash
   adb shell dumpsys gfxinfo <PACKAGE_NAME> reset
   ```
2. С помощью `dsh-android` выполни скролл списка или анимацию перехода.
3. Сними статистику рендеринга:
   ```bash
   adb shell dumpsys gfxinfo <PACKAGE_NAME>
   ```
**На что смотреть:**
- `Total frames rendered` и `Janky frames` (в идеале `< 5%`).
- `90th percentile`, `95th percentile`, `99th percentile` — должны укладываться в бюджет кадра (`<= 16ms` для 60Hz или `<= 8ms` для 120Hz).

---

## 5. Системная трассировка (Perfetto System Trace)

Для комплексного анализа взаимодействия CPU, потоков рендеринга и системных сервисов в течение 5 секунд:
```bash
adb shell perfetto \
  -c - --txt \
  -o /data/misc/perfetto-traces/trace.perfetto-trace <<EOF
buffers: {
    size_kb: 32768
    fill_policy: RING_BUFFER
}
data_sources: {
    config {
        name: "linux.ftrace"
        ftrace_config {
            ftrace_events: "sched/sched_switch"
            ftrace_events: "power/cpu_frequency"
            atrace_categories: "gfx"
            atrace_categories: "view"
            atrace_categories: "am"
            atrace_apps: "<PACKAGE_NAME>"
        }
    }
}
duration_ms: 5000
EOF
adb pull /data/misc/perfetto-traces/trace.perfetto-trace build/profiling/trace.perfetto-trace
```
*(Полученный файл можно проанализировать через `trace_processor_shell` из Perfetto SDK или открыть в ui.perfetto.dev).*

---

## Правила работы с артефактами
- Все временные файлы (`.hprof`, `.trace`, `.perfetto-trace`) сохраняй во временную директорию или удаляй после анализа, чтобы не засорять git-репозиторий.
- При оптимизации производительности всегда фиксируй метрики **ДО** и **ПОСЛЕ** изменения кода (например: процент `Janky frames`, размер `Java Heap` или время выполнения операции).
