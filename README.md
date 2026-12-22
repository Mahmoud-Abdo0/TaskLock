# TaskLock 🔒

<div dir="rtl">

**تطبيق أندرويد ضد إدمان الموبايل.** تخطّط يومك في مهام، ووقت كل مهمة يقفل TaskLock التطبيقات اللي بتسرق وقتك
(سوشيال ميديا، ألعاب، فيديوهات) لحد ما تخلّص اللي وعدت نفسك بيه.

</div>

*An Android app against phone addiction: plan your day as tasks, and while a task runs, TaskLock locks the apps that
steal your time until you finish what you promised yourself. [English below](#english).*

---

<div dir="rtl">

## الفكرة

أغلبنا بيفتح الموبايل "دقيقة" ويلاقي ساعة راحت في السكرول. تطبيقات التذكير لوحدها مش كفاية، لأن التطبيق اللي
بيلهيك على بُعد لمسة واحدة. TaskLock بيقف في النص:

1. **تخطّط:** تكتب مهمة بوقت بداية ونهاية، مثلًا «مذاكرة من 4:00 إلى 5:30».
2. **تلتزم:** أول ما المهمة تبدأ، التطبيقات اللي اخترتها تتقفل. لو فتحت إنستجرام مثلًا، هتلاقي شاشة TaskLock فيها
   مهمتك وزرار يرجّعك للشاشة الرئيسية.
3. **تتكافأ:** لما تخلّص المهمة تاخد نقاط، وسلسلة الأيام بتكبر، والنبتة اللي في الشاشة الرئيسية بتطلع لحد ما تبقى
   شجرة.

المهمة **ما بتخلصش لوحدها** لما وقتها يعدّي: بتفضل جارية والحظر مستمر لحد ما تكمّلها أو تتخطاها، فمفيش طريقة
تهرب بيها بإنك تستنى الوقت يخلص.

## إيه اللي يميّزه

- **3 أوضاع التزام:**
  - **مرن:** تقدر تؤجّل أو تتخطى، ونقطة واحدة لكل مهمة.
  - **متوسط:** استراحة بنسبة 20% من وقت المهمة، و2 لـ5 نقاط.
  - **صارم:** مفيش تخطّي ولا زرار طوارئ، و7 لـ10 نقاط.
- **حظر حقيقي:** بيغطي التطبيق المحظور حتى لو مفتوح في نافذة صغيرة (pop-up) أو نص الشاشة، ولو اديته الإذن بيأجّل
  إشعاراته عشان ما تردّش من شريط الإشعارات.
- **تطبيقات لكل مهمة:** كل مهمة ممكن يكون ليها قايمة تطبيقات محظورة خاصة بيها.
- **نقاط ومستويات وسلاسل:** من «مبتدئ» لـ«بستاني»، ونبتة بتكبر مع كل مستوى. الخصم ما بينزّلش مستواك أبدًا.
- **مراجعة نهاية اليوم** و**مؤقت تركيز** و**تقويم إنجاز**.
- **أمان:** المكالمات والرسايل والطوارئ والمنبّه ولوحة المفاتيح عمرهم ما بيتقفلوا.

## الخصوصية

- **من غير إنترنت خالص:** التطبيق مفيهوش صلاحية إنترنت أصلًا، فمفيش أي بيانات بتخرج من موبايلك.
- **مفيش إعلانات ولا تتبّع ولا حسابات أونلاين.** الحساب المحلي اختياري ومحفوظ على الجهاز بس.
- خدمة إمكانية الوصول بتعرف **اسم التطبيق اللي قدامك بس**، وما بتقراش أي نص على الشاشة.
- نسخة احتياطية مشفّرة (AES-256) بكلمة سر إنت اللي بتختارها.

## التشغيل

- **أندرويد 10 أو أحدث.** متاح بالعربي (الافتراضي) والإنجليزي، وفيه وضع داكن ووضع فاتح.
- **التثبيت:** نزّل ملف الـAPK من [آخر إصدار](https://github.com/Mahmoud-Abdo0/TaskLock/releases/latest) وافتحه على الموبايل. بعدها ادخل على **الإعدادات ← الأذونات** جوه التطبيق وفعّل
  الإشعارات والمنبّهات وخدمة الحظر. التفاصيل في [التوثيق التقني](docs/TECHNICAL.md#install).

</div>

---

## English

### The idea

Most of us pick up the phone "for a minute" and lose an hour to scrolling. Reminders alone do not help, because the
distracting app is one tap away. TaskLock stands in between:

1. **Plan:** add a task with a start and an end, for example "Study, 4:00–5:30 PM".
2. **Commit:** when the task starts, the apps you chose are locked. Opening one shows TaskLock's screen with your task
   and a way back home.
3. **Grow:** finishing a task earns points, extends your streak and grows the plant on the home screen into a tree.

A task **never ends by itself**: when its time is up it stays running, and so does the lock, until you complete it or
skip it. Waiting out the clock is not a way out.

### Features

- **Three commitment modes:** flexible (postpone or skip, 1 point), medium (breaks of 20% of the task, 2–5 points) and
  strict (no skip, no emergency button, 7–10 points).
- **Real blocking:** covers a restricted app even in a pop-up or split screen, and with notification access snoozes
  its notifications so you cannot reply from the shade.
- **Apps per task:** each task can block its own list of apps.
- **Points, levels and streaks:** from Beginner to Gardener, with a plant that grows with every level. Penalties never
  lower your level.
- **End-of-day review**, **focus timer** and **achievement calendar**.
- **Always free:** calls, messages, emergency, alarm clock and keyboard are never blocked.

### Privacy

- **Fully offline:** the app has no internet permission, so no data leaves your phone.
- **No ads, no tracking, no online accounts.** The optional local account stays on the device.
- The accessibility service reads only the name of the app in front, never the text on screen.
- Encrypted backups (AES-256-GCM) with a password you choose.

### Requirements

Android 10 (API 29) or newer. Arabic (default) and English, dark and light theme.

### Download

Get `TaskLock-x.y.z.apk` from the [latest release](https://github.com/Mahmoud-Abdo0/TaskLock/releases/latest) and open it on the phone. It updates earlier versions and keeps all data. Then turn on the permissions under Settings → Permissions in the app.

### Build from source

Needs JDK 21 and the Android SDK (platform 36, build-tools 36.0.0).

```
gradlew.bat :app:testDebugUnitTest      unit tests
gradlew.bat :app:lintRelease            lint (fails on a missing translation)
gradlew.bat :app:assembleRelease        release APK
```

Release builds are signed only when `keystore/keystore.properties` exists. The keystore is not in this repository.

### Documentation

- [Technical documentation](docs/TECHNICAL.md): permissions, scheduling, points, blocking, backups and known limits.
- [Test report](docs/TEST_REPORT.md): what was checked on a device and what was not.

### Tech stack

Kotlin · Jetpack Compose · Material 3 · Room · DataStore · WorkManager · Accessibility Service

```
domain/       rules without Android: states, points, streaks, conflicts, levels
data/         Room, TaskEngine, settings, account, encryption, backup
system/       alarms, receivers, worker, notifications, language, permission status
restriction/  blocking rules, accessibility service, block screen
ui/           Compose screens and view models
```
