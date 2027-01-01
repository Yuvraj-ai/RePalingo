# RePalingo

A personal, offline-first Android app (Android 15+, `minSdk = 35`) that delivers one well-cited arXiv paper per day on distributed systems, databases, and AI/ML.

## Features
- **Today**: Daily random well-cited arXiv paper balancing recent and foundational work, with 1 reroll/day, one-line takeaway on completion, and debug-only **Simulate Next Day** button.
- **In-App PDF Reader**: Powered by `PdfRenderer` with persistent scroll/page position and optional **Dark Reading Mode** (page color inversion, prompted on first Reader open and toggleable anytime).
- **History**: Separate **Read** and **Missed** tabs with dates, takeaways, arXiv links, and a "Read Later" option on missed papers (adds to total read without repairing streak).
- **Stats**: Current & longest streak, monthly freezes remaining (5/month, no carry-over), total papers read, and a monthly **Calendar Heatmap**.
- **Reminders & Widget**: 3 editable daily reminders (default `09:00`, `14:00`, `21:00`) that stop once today's paper is read, plus a **Jetpack Glance** home screen widget.

## Scheduling API Choice
- **Daily Rollover (`WorkManager`)**: Uses `OneTimeWorkRequest` (`ExistingWorkPolicy.REPLACE`) paired with an idempotent rollover check on app foreground (`MainActivity.onStart`) and `BOOT_COMPLETED` / `TIME_SET` / `TIMEZONE_CHANGED`.
- **Reminders (`AlarmManager`)**: Uses `AlarmManager.setExactAndAllowWhileIdle` (falling back to `setAndAllowWhileIdle` if exact alarm permission isn't granted) because Doze mode can defer WorkManager jobs by hours, whereas reminders need to fire reliably near `09:00`, `14:00`, and `21:00`.

## Citation Service
- Uses **OpenAlex** (`ids.arxiv` + `cited_by_count`) as the primary citation source. Unauthenticated calls work out of the box (100 credits/day, plenty for 1–2 papers/day).
- Optional API key: add `OPENALEX_API_KEY=your_key` to `local.properties` (excluded from git) or enter it in **Settings**.
- Includes a curated **22-paper fallback list** whose IDs and titles are verified against the arXiv Atom API.

## Build & Sideload Install
```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Install on connected Android 15 phone via ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
