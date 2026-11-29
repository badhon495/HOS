# HOS

Android app (Kotlin, Compose, Room). Main module: `app/`.

## Keeping sessions cheap

- Screenshots: resize before reading. `adb exec-out screencap -p | convert - -resize 35% shot.png`, and crop to the area being changed when possible. Never read a full-resolution screencap.
- Logs: never dump the whole log. Use `adb logcat -d -t 300 | grep -E 'AndroidRuntime|FATAL|com.hos'`.
- Builds: pipe Gradle output through `tail -40` or `grep -E 'error|warning:|FAILED|BUILD'`.
- UI iteration: batch several visual tweaks per build/install cycle instead of one change per screenshot.
