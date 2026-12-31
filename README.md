# 🧩 tiaxter Patches

Patches for use with [Morphe](https://morphe.software), which apply my changes to apps on top of their official releases.

### How to use these patches

Click the button below, or manually add this repo url to Morphe Manager: https://github.com/tiaxter/morphe-patches

<a href="https://morphe.software/add-source?github=tiaxter/morphe-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## 🩹 Patches list

<!-- PATCHES_START -->
> **[v1.10.0](https://github.com/tiaxter/morphe-patches/releases/tag/v1.10.0)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`main`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**10 patches** across **3 apps**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Hinge**](PATCHES.md#hinge-cohingeapp) | 4 | `10.16.0` | [`co.hinge.app`](https://play.google.com/store/apps/details?id=co.hinge.app) |
| 2 | [**WhatsPosed**](PATCHES.md#whatsposed-iogithubcq61techwhatsposed) | 3 | — | [`io.github.cq61tech.whatsposed`](https://play.google.com/store/apps/details?id=io.github.cq61tech.whatsposed) |
| 3 | [**WhatsPosed Business**](PATCHES.md#whatsposed-business-iogithubcq61techwhatsposedw4b) | 3 | — | [`io.github.cq61tech.whatsposed.w4b`](https://play.google.com/store/apps/details?id=io.github.cq61tech.whatsposed.w4b) |
<!-- PATCHES_END -->

## WhatsPosed: tinyasr transcription

Adds [tinyasr](https://github.com/dkaraush/tinyasr) to [WhatsPosed](https://github.com/cq61tech/WhatsPosed) as a
transcription provider that works on the device. It is the patch version of
[`feature/tinyasr`](https://github.com/tiaxter/WhatsPosed/tree/feature/tinyasr).

- A patched APK has a different signature: uninstall the official WhatsPosed first (back up its settings), then
  enable the patched one in LSPosed again. For the same reason, update by patching the new official APK.
- Differences from the fork: the tinyasr settings do not show up in the search of the WhatsPosed settings.

### When WhatsPosed is updated

Patch the new APK. The patch looks for these parts of the app and stops with an error if one is gone:

| Part | Used to |
|---|---|
| `AudioTranscript.doHook` | Allow transcription without an API key |
| `AudioTranscript.transcribeAudio(File, String)` | Send the audio to tinyasr |
| `MediaFragment.onCreatePreferences`, `MultiSelectListPreference` | Show the languages |
| `fragment_media.xml`, `transcription_provider_*` arrays | Add the settings |

They are declared in [`Fingerprints.kt`](patches/src/main/kotlin/io/github/tiaxter/patches/whatsposed/Fingerprints.kt)
and next to it. If WhatsPosed merges tinyasr, the patch says that it is no longer needed.

### When the fork is updated

| Fork (`app/src/main/`) | This repo |
|---|---|
| `java/com/wmods/wppenhacer/xposed/utils/tinyasr/*.kt` | `extensions/whatsposed/src/main/java/`, same package, unmodified |
| `cpp/tinyasr/` | `native/tinyasr/`, unmodified; then run `native/build.sh` |
| `tinyasr_*` strings | `patches/src/main/resources/whatsposed/tinyasr/values*/` |
| Changes to `AudioTranscript.kt` and `MediaFragment.kt` | `TinyAsrPatch.kt` of the extension |

## WhatsPosed: live transcription while recording

While a voice message is being recorded in a WhatsApp chat, a small window above the recording bar shows its text. It
uses the transcription provider selected in WhatsPosed, and needs the "tinyasr transcription" patch.

- The text is a field that can be edited at any time. What the user writes is never changed: new words go at the end,
  and corrections of the transcriber only reach the words that were not touched.
- The window has the main colour of WhatsApp and the background of its message field, or those of the theme chosen in
  WhatsPosed.
- **Send** discards the recording and sends the text, as edited, instead. The recording must be locked (slide up) first.
- **Language** transcribes the recording again in another language, and is remembered. If the text was edited, it is
  kept and the new language is for what comes next. With tinyasr it lists the
  languages chosen in the settings and the others of the same models.
- tinyasr writes word by word. Groq and AssemblyAI only take whole files, so their text comes a sentence at a time, and
  the audio is sent to them while recording, even if it is then discarded.
- It can be turned off below the transcription provider, in the WhatsPosed settings.

How it works, in `extensions/whatsposed/.../live/`:

| Part | Depends on |
| --- | --- |
| `RecorderHook` | `OpusRecorder` of WhatsApp: `start`, `pause`, `stop`, `freeNative` |
| `MicrophoneCapture` | Nothing: a second `AudioRecord`, because WhatsApp records with native code |
| `TranscriptWindow` | The ids of the recording bar of WhatsApp, such as `voice_note_cancel_btn_v2` |
| `WhatsPosedBridge` | Classes of WhatsPosed, by reflection; the patch checks that they exist |
| `TinyAsrLive` | `native/live_jni.cpp`, built into `libtinyasr_jni.so` by `native/build.sh` |

The names of WhatsApp were checked in version 2.27.1.71. Errors are in the log with the tag `LiveTranscription`.

## Hinge: profile history

Adds a button above "save for later" in Discover. It opens the profiles that were shown before, the last one first,
with their name and first photo. A profile opens as in Discover but without the like buttons, and says whether it was
liked. If a message was written with the like, it is shown too, with the photo or the answer that it is about.

- Hinge verifies on its servers that the app is the original one, and may limit the account that uses a modified app.
- Patch the app with its splits (`.apkm`, `.apks`): Hinge does not start with the base APK alone.
- The history starts empty, and only has profiles shown by the patched app. It is in a database of its own on the
  device and is deleted on logout. The backup patch below keeps a copy.
- Messages are saved from the version of the patch that added them: older likes have none. Those written with a like
  outside Discover are shown if the person is in the history.
- Photos are loaded again from Hinge. If one is no longer there, the initial of the name is shown.
- Profiles are saved without obfuscated names, so they still open after an update of Hinge. If the update changed what
  a profile has, the older ones only show their name and photos.
- Hinge only shows the column of buttons next to a profile, so with no profile left the history cannot be opened.

How it works, in `extensions/hinge/`:

| Part | Does |
| --- | --- |
| `HistoryPatch` | What the patches call from Hinge: a profile was drawn, a like was saved, the user logged out |
| `HistoryStore`, `ObjectCodec` | Save the profiles. `ObjectCodecCheck` checks that they can be read back |
| `HistoryDialog`, `ProfileDialog`, `Shapes` | The two screens, their icons and backgrounds |
| `MediaSaver` | The "Download photos" patch, see below |
| `HingeBridge`, `Lambdas` | Hinge is obfuscated: the patches write the calls to its code here |

What the patches look for in Hinge is in
[`Fingerprints.kt`](patches/src/main/kotlin/io/github/tiaxter/patches/hinge/Fingerprints.kt). Errors are in the log
with the tag `HingeHistory`.

## Hinge: download photos

Adds a button next to the like button of each photo and video in Discover, which downloads it. Those of the profile opened
from a chat have it too, and those of the profile history if that patch is applied.

- Photos and videos are saved in `Pictures/Hinge`, in the gallery. No permission is needed.
- They are downloaded again from the address that Hinge has for them, without the crop and the smaller size that it
  asks for to show them. If one is no longer there, it fails.
- As above, Hinge may limit the account that uses a modified app.

## Hinge: export chats

Adds "Export chat" to the ⋮ menu of a chat. It saves that chat as a text file, or all of them as a ZIP with a text file
for each, in `Download/Hinge`. The file can then be shared.

- It has the messages with their date, the comment on the like, replies, reactions, and the length and the transcript of
  voice messages. The audio and the photos are not included.
- Only the messages that Hinge has on the device are exported. If a chat is not complete, open it and export it again.
  Chats that ended are no longer there.
- Nothing is sent anywhere, but other apps with access to the files of the device can read what was exported.
- As above, Hinge may limit the account that uses a modified app.

`ChatReader` reads the database of Hinge, whose names are not obfuscated, `ChatText` writes the text and `ChatExport`
does the rest. `ChatTextCheck` checks the text. Errors are in the log with the tag `HingeExport`.

## Hinge: profile statistics

Adds a button above your own profile, next to the settings. It shows the likes received by day, day of the week and hour,
how many of the people you wrote to replied, and which of your photos and prompts brought most matches.

- Hinge only has the likes and matches of now, so each new one is copied when Hinge gets it. Of the likes from before the
  patch, only those still waiting or that became a match are there.
- A like has the time at which it was sent. If Hinge does not say what it was for, it is only counted in the totals.
- A reply is a message received after the first one that you sent. Until a chat is opened, Hinge may only have its last
  message: it is not counted if that is not enough to know.
- Only ids, dates and your own photos and prompts are saved: no names and no messages. They are in a database of their own
  on the device and are deleted on logout. The backup patch below keeps a copy.
- As above, Hinge may limit the account that uses a modified app.

`HingeDatabase` reads the database of Hinge, `StatsStore` keeps what it finds, `Stats` counts and `StatsDialog` shows it.
`StatsCheck` checks the counts. Errors are in the log with the tag `HingeStats`.

## Hinge: back up history and statistics

Saves what the two patches above collect in `Download/Hinge`, where it stays if Hinge is uninstalled. A button at the top
of both screens exports it, restores it, and turns the automatic backup off.

- The automatic backup is made when you leave Hinge, at most once a minute. There is one file, `Hinge_backup_*.zip`: the
  old one is deleted when the new one is complete. Those exported by hand, `Hinge_export_*.zip`, are never deleted.
- After Hinge is installed again, tap the button and "Restore", and choose the file. Android does not let an app read the
  files of an earlier installation on its own, so this cannot be automatic.
- A restore adds to what is there and never deletes: the same file can be restored twice, or after new profiles were seen.
- On logout a last backup is made, and it is kept when the history and the statistics are deleted. The next one is a new
  file, so a new login does not replace it.
- The photos are not in the backup, only their addresses. If one is no longer on the servers of Hinge, it is not shown.
- The file is not encrypted. It has names, answers and the messages sent with likes, and other apps with access to the
  files of the device can read it.
- As above, Hinge may limit the account that uses a modified app.

`BackupFile` writes and reads the file, and `Backup` does the rest. Errors are in the log with the tag `HingeBackup`.

## 🛠️ Building locally

- Run `./gradlew buildAndroid` with the Android SDK installed.
- The patches file is `patches/build/libs/patches-*.mpp`. Use it with
  [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) like any other.
- `native/build.sh` rebuilds the bundled native libraries. It is only needed when `native/` changes, and also needs
  the NDK, CMake and Rust.

Releases are made by `release.yml`: `feat:` and `fix:` commits pushed to `dev` make a pre-release, and to `main` a
stable release.

## 📜 License

[GNU General Public License v3.0](LICENSE), see also [NOTICE](NOTICE). tinyasr is GPL-3.0-or-later.

## WhatsPosed: voice message summary

Adds a "Summarize" button below the transcript of long voice messages (400 characters or more, about half a minute). The
summary is written on the device by the model chosen in the WhatsPosed settings, below the transcription provider. It
works with every transcription provider and needs the "tinyasr transcription" patch.

- No model is chosen at first, so the button is not shown. After choosing one, restart WhatsApp.
- The model is downloaded over Wi-Fi the first time, after a confirmation. Only one is kept: the old one is deleted when
  the new one is ready, or when the settings are opened with summaries turned off.
- Tap the button while it works to stop it. Hold a finished summary to copy it. Summaries are not saved.
- Only for arm64 processors with dot product instructions (most phones since 2019).

| Part | Role |
| --- | --- |
| `SummaryModel` | The list of models: files, hashes and chat formats |
| `SummaryPrompt` | What the model is asked |
| `VoiceSummary`, `VoiceMessages` | The button, in WhatsApp |
| `SummaryClient`, `SummaryService` | The model runs in a process of its own of the WhatsPosed app |
| `ModelFiles` | Downloads and checks the models |
| `native/summary` | [llama.cpp](https://github.com/ggml-org/llama.cpp) and its JNI bridge |

The libraries are not in git. Run `native/build-summary.sh` before building the patches; the release workflow does it.
To add a model, add it to `SummaryModel.kt` and to `summary/values/arrays.xml`. To update llama.cpp, change the commit
in `native/build-summary.sh`.
