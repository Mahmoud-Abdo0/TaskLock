# Test report

## Version 1.2.1 (version code 6), 2026-12-22

Redesign (emerald dark theme) of home, schedule, tasks, statistics, settings, the running task card, overtime and the
block screen; apps per task; optional notification snoozing. Texts, scoring, streaks, scheduling and the three modes are
unchanged. Branch `redesign-1.2.1`; the original is `main`, tag `v1.1.3-original`.

### Automated
- 129 unit tests pass (Domain 21, Engine 53, Gallery 2, Garden 7, Screen 9, System 37). New: update from database 3
  to 4 keeps tasks on the settings list; task apps saved, copied to occurrences, checked; task apps replace the settings
  only for that task; backup format 4 keeps task apps and formats 1–3 still read; snooze rules (calls, alarms, ongoing,
  protected apps, breaks, steps, overdue).
- GalleryTest renders home, schedule, tasks, stats, settings, overtime and two block screens in Arabic (RTL) and English
  (LTR) at 400×880 dp; reviewed by eye.
- Lint (release): 0 errors.
- Code review of `v1.1.3-original..redesign-1.2.1`: two problems fixed (snooze lasted until the planned end even after an
  early release; privacy page did not mention notification access).

### Real device (SM-X216B, Android 16)
- 1.2.1 installed over 1.1.3 with the same key; database 3 → 4 migration ran with no error in logcat; app and
  accessibility service running.
- Checked by hand on the device with two trial tasks (flexible, own list: WhatsApp only), both completed and deleted
  afterwards (+2 points to the user's balance):
  - New home, tasks, settings, permissions, editor and running-task screens render correctly in Arabic.
  - App picker lists installed apps with icons and names (WhatsApp appears under its Arabic name); saving keeps the choice.
  - Opening WhatsApp showed the block screen "تطبيق واتساب مقيّد الآن" with the task name, time left and the flexible
    mode's emergency button. YouTube and MBWhatsApp, which are in the settings list, opened freely: the task's list
    replaced the settings list.
  - Notification access granted by the user. At the start of the task the WhatsApp notifications already in the shade
    were snoozed (8, none left visible), each for under 10 minutes. A WhatsApp message sent during the task did not
    appear; a call came through normally; Instagram and YouTube notifications stayed. After the first task was
    completed, a new WhatsApp message was shown normally.
  - Seen while testing: Android suspends TaskLock's accessibility service for about a second while `uiautomator dump`
    runs, so the "setup incomplete" banner flashes during such dumps. This is caused by the test tool, not the app.
- Second round, two 2-minute trial tasks on the settings list, both completed and deleted afterwards (+9 points):
  - Medium (4:54–4:56 PM): at the start, the notifications already showing from Instagram, Discord, TikTok, WhatsApp
    and YouTube were all snoozed. Instagram showed the medium block screen with its name and the emergency button.
  - At 4:56 the task went into overtime: the home card turned amber with the original time, "خلصت والله", skip,
    emergency and break; TikTok showed the amber overtime block screen. The snoozes that ended at 4:56 were snoozed
    again, until 5:06, with none visible.
  - Completed at 4:57 (+2). All snoozed notifications came back at 5:06, within 10 minutes as stated in the app.
  - Strict (5:08–5:10 PM): Discord's block screen and the home card had no emergency, skip or break. In overtime only
    "خلصت والله" was offered and Instagram's block screen showed the overtime in amber. Completed (+7).
  - English UI (rail on the left) and the light theme checked on home, statistics, schedule and settings; the
    user's settings (Arabic, theme "System") restored afterwards.
- Not checked on the device: a break taken during a task, rotating the screen.

## Version 1.1.3 (version code 5), 2026-12-19

Change: in strict mode the Break Period is 5 minutes for every full hour and does not exist under one hour. Tasks that have not
begun get the new rule; a task that was running during the update keeps its allowance.

| Check | Result |
|---|---|
| Unit tests: `DomainTest` 21, `EngineTest` 51, `SystemTest` 33, `ScreenTest` 9, `GardenTest` 7 | **121 passed, 0 failed** |
| Lint | 0 errors, 10 warnings |
| APK `release/TaskLock-1.1.3.apk` | Same certificate; SHA-256 `82E509E2A7BE3DF8B7780DB3AB0992FFD0714F3947F90AE98DCED40B606490DD` |

## Version 1.1.2 (version code 4), 2026-12-19

Changes: tasks stay active past their end until the user resolves them, Skip only after the end, start button after a locked
start, growing plant on the home screen, new colours, database version 3.

| Check on the PC | Result |
|---|---|
| Unit tests: `DomainTest` 21, `EngineTest` 50, `SystemTest` 33, `ScreenTest` 9, `GardenTest` 7 | **120 passed, 0 failed** |
| Lint | 0 errors, 10 warnings (the same kinds as before) |
| Update of a version 2 database with points, history and a running task | Nothing lost; `integrity_check` and `foreign_key_check` clean |
| Plant and text contrast | Every plant colour at 25% leaves text at 4.5:1 or more, light and dark |
| Home screen drawn at 320, 400 and 800 dp, Arabic and English | Looked at; buttons still take touches |
| APK `release/TaskLock-1.1.2.apk` | Signed with the same certificate; SHA-256 `9F425D8F939D3B993E7DE3D3CAF01ED86A673AB3FF280C673B9DE38C020803CA` |

Checked on the tablet (Samsung SM-X216B, Android 16):

| Check | Result |
|---|---|
| Update over 1.1.1 | Works: tasks and settings kept, accessibility service still running |
| Flexible task before its end | Complete, postpone, emergency. No Skip |
| The same task at its end (11:25) | Stayed active as overdue, planned time and overtime shown, Skip appeared, nothing deducted |
| Notification at the end | Shown: time is over, task still active |
| YouTube (restricted) before and after the end | Covered both times; the block screen shows the overtime |
| App info page before and after the end | Closed by itself both times |
| Next task due while the first was overdue | Waited |
| Completing the overdue task | +1 point; the next task started at once and kept its 11:30 end |
| Skip dialog | Shows the penalty and asks. Cancelled, not confirmed |
| Button "خلصت والله" on a running task | Shown |
| Strict task (the final APK) before its end | Starts on time; only Complete and Break, no Skip, no Emergency |
| Seedling on the home screen | Shown behind the greeting, also above a running task in the final APK |

**Not checked on the device:** starting with a locked screen and the Start button, confirming a skip, a strict task in
overtime, an expired task, a break in overtime, a restart of the tablet, the growth animation and the pictures of levels 2 to
6. These are covered by unit tests or pictures drawn on the PC only.

After these checks only the look of the plant was changed (soft edges, smaller while a task runs), and the final APK was
installed again.

## Version 1.1.1 (version code 3), 2026-12-19

Changes: the Arabic complete button now reads "خلصت والله"; the App info page is closed during a task that restricts apps (always on, no setting).

| Check | Result |
|---|---|
| Unit tests: `DomainTest` 21, `EngineTest` 39, `SystemTest` 29, `ScreenTest` 7 | **96 passed, 0 failed** |
| Lint | 0 errors, 10 warnings |
| APK `release/TaskLock-1.1.1.apk` | Signed with the same certificate; SHA-256 `0C79388F9E21F5AF2A941F2BAA29EAEFE2FAB899FA380C3F0E4B0826E0E389B3` |
| Update over 1.1.0 on the tablet | Works, tasks kept, service still running |
| App info stays open without a task | Works (checked with an earlier build of 1.1.1) |
| App info is closed during a task | **Not checked on the device yet**, rule covered by a unit test |
| New button text on a running task | **Not seen on the device yet** |

The blocking checks below were made with 1.1.0 and not repeated.

## Version 1.1.0 (version code 2), 2026-12-18

## Build

| Check | Result |
|---|---|
| Compilation (debug and release, R8 minified) | Passes |
| Unit tests: `DomainTest` 21, `EngineTest` 39, `SystemTest` 28, `ScreenTest` 7 | **95 passed, 0 failed** |
| Lint (`lintRelease`, fails on missing translations) | 0 errors, 10 warnings (5 plurals, 2 screen size, 1 each: discouraged API, data extraction rules, obsolete SDK check) |
| Release APK `release/TaskLock-1.1.0.apk` | Signed, `apksigner verify` passes |
| Signing certificate, 1.0.0 and 1.1.0 | The same: `8ffbb736ec1c993f8b3a308c0c608170a80c6cc9b661220add01c4af6b26ad57` |
| Internet permission in the APK | None |

SHA-256 of the APK: `5ECC30837C987D1570250035159F56C4546ED60AE1640A9FA536DC8D1EC4D300`

The unit tests run on the PC (JVM and Robolectric). They cover the point rules, penalties and duplicate prevention, the
daily streak, the break allowance, sequential tasks, reminders, the full reset, backup of both formats, the blocking
rules, the migration from a real version 1 database, and the screens.

The accessibility service itself (order of window events, overlay, block screen) has **no unit tests**. It was checked on
the device only.

## Real device

Samsung SM-X216B (Galaxy Tab), Android 16, gesture navigation, Arabic system language. Checked over adb.

### Update from 1.0.0

Installed with `install -r` over 1.0.0. The first install time did not change. Task, history, balance and the enabled
accessibility service were kept. The unfinished strict task now shows 7 points by the new rules.

### Blocking (the released APK)

A restricted app (Samsung calculator) was opened during a medium task. "Blocked" means that the full-screen block screen
had the focus and the overlay was shown.

| Check | Result |
|---|---|
| Opened 10 times from memory without a pause, 10 times after 1 s, 10 times from a cold start | 30 of 30 blocked |
| Samsung handle at the top, pop-up button and split button | No effect, stays full screen |
| Restricted app started as a pop-up (freeform window) | Covered by the full block screen |
| Restricted app opened while TaskLock is in split screen | Split screen ends, full block screen |
| Notification shade over the block screen | Opens; block screen is back after closing it |
| Recents, then Home | Recents and the home screen open normally; the restricted app is blocked when opened again |
| Home button and Open my task on the block screen | Both leave it and stay there |
| Pop-up left open when a break ends while TaskLock has the focus (needs the visible-windows consent) | Window content covered after 60 s of a 1-minute break; a tap on it has no effect; the cover goes when the window is closed |

The script step for quick switching counted wrongly (a shared loop variable), so its number is not used here. In its last
round Home was pressed while the block screen was opening, and the block screen stayed in front.

### Other checks

Rows marked (debug) were run in a separate debug installation, so that the user's data was not touched.

| Check | Result |
|---|---|
| Medium task: Complete, Skip, Emergency, Break Period with remaining allowance | Works |
| Break of 1 minute: restricted app opens, then is blocked again by itself with the app still in front | Works |
| Emergency ends the task, no points lost | Works |
| Editor: no points field, reward shown automatically; reminder choice only for tasks over 60 minutes | Works |
| Strict task of 90 minutes: only Complete and Break Period, allowance 7:30, reward 10 (debug) | Works |
| Deadline reminder 10 minutes before 11:30 PM: alarm set for 11:20 PM (debug) | Set correctly; delivery not observed |
| Overlapping task refused with name, time and days of the other task (debug) | Works |
| Full reset with a running strict task: tasks and statistics empty, notification gone, no pending alarm, language kept (debug) | Works |
| Statistics: daily percentage, daily streak, thresholds | Shown |
| English settings, tasks, statistics and reset dialog, left to right (debug) | Works |

### Not checked on the device

- Restart of the tablet, clock and time zone changes (also during a break). Covered by unit tests only.
- Delivery of the deadline reminder and of the reminder before the next task.
- The block screen during a strict task. The strict task card was checked.
- Dragging an app from Recents or the edge panel into split screen or a pop-up by hand. The windows were started over adb.
- An incoming call and the power menu while the block screen is shown.
- Do Not Disturb, the local account, JSON export, other devices and Android 10-15.

## Bugs found and fixed in 1.1.0

1. **Lock screen bypass.** The block screen was an ordinary resizable activity, so Samsung could turn it into a pop-up or
   half of a split screen. It now refuses resizing, closes itself in a multi-window mode, and an overlay window of the
   accessibility service, which cannot be moved or resized, lies above it.
2. The first overlay also covered the status bar and blocked the notification shade. It now ends at the system bars and
   makes way for system panels.
3. The block screen came back while the user was going home.
4. Sometimes a restricted app was not blocked. A trace of one miss showed that the service had just been restarted by
   Android with the app already open, which sends no event. With the visible-windows consent the service now looks at the
   focused window when it starts. Events are also no longer delayed by 100 ms, which could have merged two of them.
5. A task that was postponed after waiting for another one could not expire. The waiting mark also survived a time zone
   change or a clock moved back.
6. The home screen counted records from before a reset made in 1.0.0, while the statistics did not.
7. Percent signs in an English text were read as format arguments (found by lint).
