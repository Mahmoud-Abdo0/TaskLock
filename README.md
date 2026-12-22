# TaskLock

Native Android app (Kotlin, Jetpack Compose, Material 3) for planning daily tasks and keeping to them.
Arabic is the default language, English is the alternative. Android 10 (API 29) and newer.
It works offline and has no internet permission.

**Build and test status:** see [docs/TEST_REPORT.md](docs/TEST_REPORT.md).

## Build

Needs JDK 21 and the Android SDK (platform 36, build-tools 36.0.0). Put the SDK path in `local.properties`:

```
sdk.dir=D\:/AndroidDev/sdk
```

The build folder must stay inside the project, because KSP (Room) fails when it is on another drive. On this PC
`build` and `app\build` are directory junctions to `D:\AndroidDev\build\TaskLock`, so OneDrive does not sync build
output. `gradlew clean` deletes such a junction; recreate it with `mklink /J app\build D:\AndroidDev\build\TaskLock\app`.

```
gradlew.bat :app:testDebugUnitTest      tests
gradlew.bat :app:lintRelease            lint, fails on a missing translation
gradlew.bat :app:assembleRelease        APK
```

A release APK is signed when `keystore/keystore.properties` exists (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`). Keep a copy of that folder: Android only accepts updates signed with the same key.

## Install

The ready APK is `release/TaskLock-1.1.3.apk` (signed, minified). It updates every earlier version without uninstalling and keeps all data.

1. Copy the APK to the phone and open it, or with USB debugging: `adb install -r release\TaskLock-1.1.3.apk`.
2. Allow "Install unknown apps" for the app you opened it with.
3. Open TaskLock. A banner on the home screen lists any missing permission.

## Permissions (Settings > Permissions in the app)

| Permission | Why | Without it |
|---|---|---|
| Notifications | Tell you a task has started | No reminders |
| Alarms and reminders | Start and end tasks on the minute | Android may delay them |
| Accessibility service | Notice a restricted app opening and cover it | No app is blocked |
| Battery optimisation (optional) | Fewer delays on some phones | Tasks may start late |
| Notification access (optional, 1.2.1) | Snooze notifications of restricted apps during a task, so nobody replies from the shade | Notifications and their reply buttons stay usable during tasks |

On Android 13 and newer, an APK installed by hand may show "Restricted setting" for accessibility. Open App info,
tap the ⋮ menu, choose "Allow restricted settings", and try again.

The accessibility service uses the name of the app in front and, after a separate consent, the list of visible windows
(app name and position) to cover pop-ups and split screen. Android gives that list only together with the technical
ability to read window content (`canRetrieveWindowContent="true"`). TaskLock does not use it: it reads the package name
of a window and nothing else. After an update from 1.0.0 the list stays off until the user agrees under Settings >
Permissions; everything else keeps working. There is no "draw over other apps" permission, because the service has its
own overlay window.

## How scheduling works

`TaskEngine.reconcile()` compares stored data with the clock. It creates missing occurrences, starts those that are due
and marks those that are past their end as overdue. Running it again changes nothing.

- One alarm exists at a time, set for the next event. A new one replaces the old one, so duplicates cannot occur.
- It runs on each alarm, when the app opens, and after a restart, an app update, or a time or timezone change. WorkManager
  also runs it about every 15 minutes as a safety net.
- Each occurrence has the id `taskId:day`, with a unique index on task and day.
- Upcoming tasks keep their wall clock time when the timezone changes.
- **A task never ends by itself.** At its scheduled end it becomes `OVERDUE`: still the current task, still restricting
  apps, without any penalty. The user completes it, or skips it where the mode allows that. Skip does not exist before the
  scheduled end, and never in strict mode. The time past the end is stored as overtime and does not change the reward.
- Tasks run one after another. While one is unresolved no other starts. A task that had to wait starts as soon as the
  earlier one is resolved and keeps its own deadline, reward and break allowance.
- If the whole time of a waiting task passes, it becomes `EXPIRED`. It never runs, restricts nothing, costs nothing and does
  not hold up later tasks. It stays on the home screen until the user completes it, or skips it where the mode allows that.
  An expired strict task can only be completed.
- Overlapping times are refused when a task is saved, with the name of the other task.
- **Presence.** When a task is due, TaskLock asks Android once whether the screen is on and unlocked. If so, it starts. If
  not, it becomes `AWAITING_START` and begins when the user presses "Start task". The accessibility service opens TaskLock
  at unlock; without the service there is a notification. Restricted apps lead to the same button until then, otherwise
  locking the phone would be a way around the restriction. No polling, no extra permission.

```
PENDING        -> ACTIVE, AWAITING_START, EXPIRED, TECHNICAL_FAILURE
AWAITING_START -> ACTIVE, EXPIRED, EMERGENCY_INTERRUPTED
ACTIVE         -> COMPLETED, OVERDUE, POSTPONED, EMERGENCY_INTERRUPTED
POSTPONED      -> ACTIVE, OVERDUE, COMPLETED
OVERDUE        -> COMPLETED, SKIPPED, EMERGENCY_INTERRUPTED
EXPIRED        -> COMPLETED, SKIPPED
```

Moving the clock back also leads back to `PENDING` or `ACTIVE`. `PENDING` is what the specification calls scheduled, and
`EMERGENCY_INTERRUPTED` is its cancelled. `MISSED` exists only in history from before 1.1.2; nothing leads to it any more.
`TECHNICAL_FAILURE` is recorded only when TaskLock did not run at all between the start and the end of a task, so the task
never began (phone off, app force stopped). It costs nothing. A task that had begun is never ended by this.

## Reminders

- **Before the deadline**, chosen per task: off, 5, 10 or 15 minutes. Only for tasks planned for more than 60 minutes.
- **Before the next task**, in Settings: off (default), 5, 10 or 15 minutes. Never while another task is running.

Each is sent once per deadline or start time, and again only when that time changes.

## Points and streaks

Points cannot be entered by hand. They depend on the mode and the planned length (59 minutes is short, 60 is long):

| Mode | Under 60 minutes | From 60 minutes |
|---|---|---|
| Flexible | 1 | 1 |
| Medium | 2 | 5 |
| Strict | 7 | 10 |

| Result | Points | Streak of that task |
|---|---|---|
| Completed | + the task's points | +1 |
| Skipped | −2, never below 0 | back to 0 |
| Time over, postponed, emergency, technical failure | no change | no change |

With 1 point left, a penalty is stored as intended 2, actual 1. State, points, streak and history are saved in one database
transaction, and a unique index allows at most one transaction per occurrence. Levels use lifetime points, so penalties
never lower them.

**Levels and the plant.** The plant behind the home screen shows the level. It is drawn in code (`ui/Garden.kt`), at 25%
opacity, and takes no touches.

| Level | Lifetime points | Picture |
|---|---|---|
| Beginner | 0 | Seedling |
| Consistent | 100 | Larger plant with more leaves |
| Disciplined | 500 | Stem with branches |
| Advanced | 1500 | Young tree |
| Elite | 4000 | Large tree |
| Gardener (new in 1.1.2) | 8000 | Large tree with birds, grass, bushes and flowers |

The first five thresholds are the same as before. The growth animation plays once per new level; the last level shown is
remembered on the device. The picture never gives points.

**Daily streak.** A day is decided once all its tasks are resolved, so never while one is overdue or expired. It counts when 75% (flexible), 90% (medium) or 100%
(strict) were completed. The specification does not say what applies to a day with several modes, so the strictest one
decides. Emergency stops and technical failures are left out of the percentage. Days without tasks change nothing.

**Break Period** opens the restricted apps for a chosen time. Medium: 20% of the planned length. Strict: 5 minutes for
every full hour (90 minutes give 5, 120 give 10) and none under one hour. It can be split, one session at a time, and only the time really used counts. It is measured with the clock
since boot, so changing the date gives nothing; after a restart the larger of both clocks is used.

**Reset statistics** deletes all tasks, history, points, streaks and break records, cancels notifications and the alarm,
and lifts restrictions. Language, settings, restricted apps and the local account stay.

## App restrictions: what to expect

- During a task, overtime included, opening a restricted app shows TaskLock's screen with the task and a home button, and outside strict mode
  an emergency button. The screen has two layers: an activity that replaces the app, and an overlay window of the
  accessibility service that cannot be minimised, resized, split or turned into a pop-up.
- The overlay makes way for phone calls, the lock screen and system panels such as notifications.
- Phone, messages, emergency, settings, home screen, keyboard and alarm clock are never blocked.
- The emergency button releases the phone before anything is written to the database. Strict mode has none.
- While a task that restricts apps is active, the service closes Android's App info page and goes to the home screen, so
  that TaskLock is not force stopped. There is no switch for this; the app says so in the consent text and on the
  Permissions page. The page is recognised by its class name (`InstalledAppDetails`), so it applies to the pages of all
  apps. It is free during a break and once the task is resolved. Phones with another App info screen and the way through
  Settings > Apps may not be covered.
- **Apps per task (1.2.1).** In the task editor, when "Restrict apps" is on, a task uses either the apps in the settings
  (the default, and every task from before 1.2.1) or its own list, chosen with icons and names. A task's own list
  replaces the settings list for that task only; the settings list is never changed. Only one task runs at a time, so
  the running task alone decides what is blocked, and the next task brings its own rule.
- **Notifications (1.2.1, optional).** With notification access, notifications of the apps the running task restricts
  are snoozed in steps of up to 10 minutes and snoozed again while the restriction lasts, so a reply button cannot be
  used. Calls, alarms, missed calls and ongoing notifications are never touched, nor are protected apps. Nothing is
  hidden during a break or after the task is resolved; snoozed ones come back by themselves within 10 minutes. A
  notification may flash for a moment before it is snoozed. Access can be revoked in Android's settings at any time.
- The user can always turn the service off in Android settings. TaskLock does not try to prevent that. A real kiosk (Lock
  Task mode without a way out) is open only to a Device Owner, which needs a factory reset to set up.

## Backup and restore (Settings > Backup and restore)

- **Encrypted backup** (`.tlbackup`): everything, AES-256-GCM with a key derived from your password. A lost password
  cannot be recovered.
- **Export** (`.json`): readable, not encrypted, without the local account.
- **Restore** checks the file, shows its contents, asks, then replaces all data in one transaction. Time since the backup
  causes no penalties. It is refused while a task is running. Overdue tasks in a backup come back as expired, for the user
  to decide.

## Known Android limitations

- Presence means "screen on and unlocked". A screen left on counts as present, because without a camera or sensors, which
  TaskLock does not use, Android cannot tell whether somebody is there.
- If Android delays the alarm until the phone is unlocked, the task starts normally at that moment.
- A strict task stays restricted until it is completed, however long that takes. The ways out are completing it or turning
  the service off in Android settings.
- After "Force stop", Android runs nothing from TaskLock until it is opened again.
- Some manufacturers stop background apps. Alarms can also be late in Doze or without the alarm permission.
- A restricted app may be visible briefly before it is covered. Without the consent for visible windows, a pop-up that is
  not in use may stay visible; touching it brings the block screen back.
- If Android restarts the service while a restricted app is open, that app is covered at once only with the same consent.
  Otherwise it is covered at the next change of window.
- A message or internet call that appears at the top while the block screen is shown can be hidden behind it. It is in the
  notification shade, and everything is free after the Home button.
- If Home is pressed at the moment the block screen is opening, the block screen can stay in front. Its Home button or the
  Back gesture leaves it.
- Internet calls inside a restricted app are blocked, so do not restrict an app you need for calls.
- Android does not let an app change the sound of an existing notification channel. Switching sound or vibration therefore
  creates a different channel, and custom changes made in Android settings belong to the previous one.
- Publishing on Google Play requires a declaration and review for the accessibility service.
- While a tool such as `uiautomator` or another automation client is connected, Android pauses other accessibility
  services, TaskLock's included. TaskLock then shows blocking as not working, which is true at that moment.

## Not finished or not verified

- Checked on one device only (Samsung SM-X216B, Android 16). Not tried on Android 10–15 or other manufacturers.
- Not checked on a device: restart recovery, time zone and date changes, delivery of the two reminders, an incoming call or
  the power menu over the block screen, Do Not Disturb, the local account, JSON export. The full list is in
  [docs/TEST_REPORT.md](docs/TEST_REPORT.md).
- The accessibility service has no unit tests. It was checked on the device.
- No instrumented (on-device) test suite; device checks were done by hand over adb.


## Project layout

```
domain/       rules without Android: states, points, streaks, conflicts, levels
data/         Room, TaskEngine, settings, account, encryption, backup
system/       alarms, receivers, worker, notifications, language, permission status
restriction/  blocking rules, accessibility service, block screen
ui/           Compose screens and view models
```

Settings are kept in DataStore. The language is in SharedPreferences, because Android needs it before an asynchronous read
can finish. The database is at version 3. The migration from 2 to 3 adds the column `overtime` and changes nothing else.
The migration from version 1 only adds columns and a table: finished records,
transactions, balances and streaks keep their values, and only tasks that have not finished get the new reward.
Destructive fallback is off: a missing migration stops the app from opening the database and does not erase it.
