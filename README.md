# Storage X-ray

An Android app that shows what is filling your phone, how it grows over time, and what is safe to remove.
Everything runs on the phone. No account, no ads, no cloud.

## What it does

- **X-ray:** a live map of your storage by apps, photos, chats, downloads and the rest, with a used-space chart, a "full by" forecast and the apps and folders that grew this week.
- **History:** a snapshot every few hours in the background, so you can see how each app and folder grows, which day of the week fills the phone, and big jumps on a timeline.
- **Apps:** true size of every app split into app, data and cache, how much it grew this week, when you last opened it, and a refill detector that tells you when clearing an app's cache is pointless (and where to set a limit inside that app instead).
- **Clean:** exact duplicates, copies kept by several apps, similar and blurry photos, likely WhatsApp forwards, old screenshots, old downloads, install files for apps you already have, big videos and files, leftovers from removed apps and empty folders. Every item says why it is there and how safe it is (Safe, Check, Careful). Only Safe items are picked for you.
- **Safe bin:** nothing is deleted straight away. Removed files wait in a bin for 7 days (you choose 3 to 30) and can be put back exactly where they were.
- **Rules:** for example "WhatsApp videos I received, older than 30 days, to the bin". Rules run on their own and you can preview what they match.
- **Budgets:** get a notification when an app or folder grows past a size you pick.
- **Shrink:** make big photos and videos smaller in place. The original goes to the bin, and a file that wouldn't shrink by at least 20% is left alone.
- **Copy to computer:** your computer downloads picked files over Wi-Fi with a browser and a one-time code. Then move the copied files to the bin.
- **Power (with Shizuku, no root):** clear any app's cache or every cache at once, see Android/data and obb sizes, freeze or deep-sleep apps you don't use, take back their permissions, animation speed, screen size (reverts in 15 seconds unless you keep it), refresh rate, Private DNS ad blocking and more. Every change is logged and can be undone.
- **Learn:** short lessons on cache, app data, Android/data, how duplicates are found and how the forecast works.
- Home-screen widget, weekly summary, and a shareable "I freed X GB" card.

## Install

Open the [latest release](../../releases/latest) on your phone and tap the `.apk` file. Android asks you to allow installs from your browser the first time.

Each build installs over the last one, so your history and bin stay.

## Permissions and why

| Access | Why |
|---|---|
| Usage access | True app sizes and when you last opened each app |
| All files access | Scanning folders, finding copies, and the safe bin |
| Notifications | Budgets, the "running out" warning, rules and the weekly summary |
| Shizuku (optional) | Caches, hidden app folders and the Power tools |

The only network use is the copy-to-computer server, which listens on your Wi-Fi address only while that screen is open.

## Build it yourself

Pushes to `main` build a signed APK in GitHub Actions and publish it as a release. Other branches run the unit tests and a compile check.
Emulator tests (Android 10, 13, 14 and 15) run from the Actions tab, or by pushing to the `e2e-run` branch.

```
./gradlew :core:test assembleDebug
```

`core/` is plain Kotlin with the logic (classification, growth, forecast, refill detector, duplicates, rules, safety) and its unit tests. `app/` is the Android app in Jetpack Compose.
