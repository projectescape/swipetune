# SwipeTune 0.7.0 performance audit

Tested on December 27, 2026. The baseline is the unoptimized 0.7.0 feature build from this development pass, before the performance fixes. It includes the new library and Spotify tools. It is distinct from the older public RC.

## On a physical Android 17 phone

The non-debuggable benchmark variant used separate storage and a 907-song device library. The baseline had no shrinking. The optimized variant used release settings, including R8. Each run started with an indexed library. Four process-cold launches used Android's activity startup timer. This measures the first frame, which can include a loading screen. It does not time first-run indexing.

| Measurement | Baseline | Optimized |
| --- | ---: | ---: |
| Median time to first frame | 230 ms | 124.5 ms |
| Median memory after scroll, total PSS | 137.2 MiB | 103.9 MiB |
| Median memory after navigation, total PSS | 160.0 MiB | 128.2 MiB |
| Scroll frames marked janky by Android | 17 / 1,514 (1.12%) | 14 / 1,524 (0.92%) |
| Navigation frames marked janky | 17 / 809 (2.10%) | 21 / 809 (2.60%) |
| Navigation 99th percentile by pass | 53, 34, 28 ms | 28, 24, 22 ms |

Navigation has shorter long stalls and four more missed deadlines in this sample. The individual screen check showed occasional misses around tab changes, opening Settings and returning to the library. Grid scrolling was usually smooth. First use of each destination and back navigation deserve further frame traces. These small samples do not establish a significant change in the missed-frame rate.

### Repeat the phone measurements

1. Build with `./gradlew :app:assembleBenchmark`. Install `app/build/outputs/apk/benchmark/app-benchmark.apk` on a test device. Grant music permission. Wait for indexing to finish.
2. Use `adb shell am start -S -W -n dev.swipetune.app.benchmark/dev.swipetune.app.MainActivity` four times. Record TotalTime and allow the screen to settle between launches.
3. Use `adb shell dumpsys gfxinfo dev.swipetune.app.benchmark reset` before each pass. Scroll Songs up three times and down three times. Then reset the counters and visit Albums, scroll the grid, switch to Artists and Songs, open Settings and press Back. Use roughly 325 ms swipes covering 40% of the screen and 630 ms between inputs.
4. Record `adb shell dumpsys gfxinfo dev.swipetune.app.benchmark` and `adb shell dumpsys meminfo dev.swipetune.app.benchmark` after each pass. Repeat the two routes three times. Keep refresh rate, font scaling, account state and device constant.

## Playback, storage and scanning

- On an Android 16 ARM64 emulator with host graphics, 1,512 silent fixtures filled the queue. Eight warm Next taps gave median ADB-to-playing observations of 91 ms before and 81 ms after. The first eight taps after installing the signed update measured 111.5 ms. The sample includes shell and media-session polling overhead. It cannot establish audible latency. A run while Gradle was compiling showed substantial host contention and was excluded. Software rendering was much slower and was measured separately.
- An upgrade from the signed GitHub RC kept the favorite, queue, and paused position. The full-player scrubber moved to about 44.6 seconds. A subsequent package update restored that position and queue item. The release also opened the queue, song details, Settings, Spotify connection and duplicate tool. No live account mutation was part of the performance test.
- Queue edits publish a versioned snapshot. Playing writes only a small position checkpoint every five seconds. Pausing stops that timer. The widget refreshes on track changes. Position polling in the activity stops while hidden or paused. The fade timer runs only when enabled.
- Session parsing runs off the UI thread. The index compares previously active metadata to new rows, handles changed and missing files transactionally, and batches URI queries. Regression tests include an unchanged 10,000-row index and a real SQLite scan with 2,050 tracks, deletion and restoration.
- Search filters an existing ordering. Tabs reuse sorted lists. Inactive menus, duplicate grouping and repeated checks for absent embedded artwork no longer add the same work to each row. Spotify cover requests use a bounded per-account memory cache, size limits and at most three concurrent downloads.
- The equal-duration stress case previously stayed at zero while the scanner decoded a large group. The sliding window now compares each song to prior candidates and releases fingerprints when they leave the time window. Progress advanced on the signed build. A test checks candidate coverage against exhaustive enumeration. A dense group still requires up to quadratic comparisons and the UI caps each batch at 500 results.
- The universal APK went from 73.3 MiB before optimization to 19.6 MiB. The release keeps JNI entry points and the optional FFmpeg renderer. Retain the matching R8 mapping locally for crash analysis.

## Remaining measurement gaps

Physical audio output latency, Bluetooth transitions, battery drain over a long listening session, large cloud playlists under throttling, and frame times on lower-end phones need separate measurements. The full session JSON is still rewritten for library edits and a full MediaStore query is still required to detect changes. File decoding remains the main cost of the first duplicate scan.
