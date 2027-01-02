# 🧩 tiaxter Patches

Patches for use with [Morphe](https://morphe.software), which apply my changes to apps on top of their official releases.

### How to use these patches

Click the button below, or manually add this repo url to Morphe Manager: https://github.com/tiaxter/morphe-patches

<a href="https://morphe.software/add-source?github=tiaxter/morphe-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## 🩹 Patches list

<!-- PATCHES_START -->
> **[v1.11.0-dev.34](https://github.com/tiaxter/morphe-patches/releases/tag/v1.11.0-dev.34)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**20 patches** across **3 apps**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Hinge**](PATCHES.md#hinge-cohingeapp) | 4 | `10.16.0` | [`co.hinge.app`](https://play.google.com/store/apps/details?id=co.hinge.app) |
| 2 | [**WhatsPosed**](PATCHES.md#whatsposed-iogithubcq61techwhatsposed) | 8 | — | [`io.github.cq61tech.whatsposed`](https://play.google.com/store/apps/details?id=io.github.cq61tech.whatsposed) |
| 3 | [**WhatsPosed Business**](PATCHES.md#whatsposed-business-iogithubcq61techwhatsposedw4b) | 8 | — | [`io.github.cq61tech.whatsposed.w4b`](https://play.google.com/store/apps/details?id=io.github.cq61tech.whatsposed.w4b) |
<!-- PATCHES_END -->

## WhatsPosed: tinyasr transcription

Adds [tinyasr](https://github.com/dkaraush/tinyasr) to [WhatsPosed](https://github.com/cq61tech/WhatsPosed) as a
transcription provider that works on the device. It is the patch version of
[`feature/tinyasr`](https://github.com/tiaxter/WhatsPosed/tree/feature/tinyasr).

- A patched APK has a different signature: uninstall the official WhatsPosed first (back up its settings), then
  enable the patched one in LSPosed again. For the same reason, update by patching the new official APK.
- Differences from the fork: the tinyasr settings do not show up in the search of the WhatsPosed settings, and tinyasr is
  told the name of the chat and of who sent the message, so that it recognizes them when they are said.
- The transcription settings of WhatsPosed are moved from "Audio" to a group of their own, with those of the patches. Their
  order is in `BundledResources.kt`.
- The "Show the transcription model" setting writes below each new transcript which model made it, with any provider. The
  summaries do not read that line.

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
| `java/com/wmods/wppenhacer/xposed/utils/tinyasr/*.kt` | `extensions/whatsposed/src/main/java/`, same package. Only the `context` of `TinyAsr.kt` and `TinyAsrNative.kt` is added |
| `cpp/tinyasr/` | `native/tinyasr/`, with `setContext` added to the bridge; then run `native/build.sh` |
| `tinyasr_*` strings | `patches/src/main/resources/whatsposed/tinyasr/values*/` |
| Changes to `AudioTranscript.kt` and `MediaFragment.kt` | `TinyAsrPatch.kt` of the extension |

### When tinyasr is updated

The "Update tinyasr" workflow looks for new code every week. It builds the libraries, compares the mistakes of the old
and of the new version on Italian voice messages, and opens a pull request to `dev`: merging it publishes a pre-release.
GitHub only runs it once it is in `main`. If it fails, the way to use tinyasr has changed.

To do it by hand, run `native/update-tinyasr.py` and then `native/build.sh`. New models do not need any of this: WhatsPosed
downloads them by itself.

## WhatsPosed: Parakeet transcription

Adds [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) by NVIDIA as another transcription
provider that works on the device. It makes about half the mistakes of tinyasr, but takes 4-5 times as long and its model
is larger (670 MB). On 60 Italian sentences of [FLEURS](https://huggingface.co/datasets/google/fleurs), compressed like
voice messages, these are the wrong words:

| | Parakeet | tinyasr |
| --- | --- | --- |
| Clean | 1.9% | 4.7% |
| Faster, with noise | 5.6% | 9.7% |
| Joined into long messages | 2.3% | 5.0% |

- Choose it as the transcription provider. The model is downloaded over Wi-Fi at the first voice message, and deleted when
  the settings are opened after choosing another provider.
- Until the model is there, or if it does not work, tinyasr transcribes instead. So it needs the "tinyasr transcription"
  patch. The live transcription while recording uses tinyasr, and Parakeet to correct it: see below.
- It knows 25 European languages and finds out by itself which one is spoken. If the languages chosen for tinyasr include
  another one, tinyasr first finds out which one is spoken, and only transcribes those that Parakeet does not know. A
  message that mixes languages may lose some sentences.
- Only for arm64. While it transcribes it takes about 1 GB of memory, which is freed a minute later.

| Part | Role |
| --- | --- |
| `LocalSpeech` | When it can be used, called by `TinyAsrPatch` |
| `SpeechModel` | The files and the languages of each model |
| `SpeechClient`, `SpeechService` | The model runs in a process of its own of the WhatsPosed app. WhatsApp decodes the audio and sends it |
| `SpeechFiles` | Downloads and checks the model |
| `ParakeetEngine`, `native/parakeet` | The bridge to [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0), which runs the model with [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT) |

The libraries are not in git. Run `native/build-parakeet.sh` before building the patches; the release workflow does it.
The model is under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), converted by the authors of sherpa-onnx.

## WhatsPosed: Cohere and GigaAM transcription

Adds two more transcription providers that work on the device, next to Parakeet and with its rules: the model is downloaded
over Wi-Fi after choosing it, deleted after choosing another one, and tinyasr transcribes when it cannot be used.

- [Cohere Transcribe 2 Nano](https://huggingface.co/CohereLabs/cohere-transcribe-2.0-nano) (Apache 2.0): 490 MB, and about
  1.5 GB of memory. Arabic, simplified Chinese, Dutch, English, French, German, Greek, Italian, Japanese, Korean, Polish,
  Portuguese, Spanish and Vietnamese.
- [GigaAM Multilingual v2](https://huggingface.co/ai-sage/GigaAM-Multilingual-v2) (MIT): 800 MB, and about 1.7 GB of memory.
  Dutch, English, French, German, Italian, Polish, Portuguese, Romanian, Russian, Spanish and 11 languages of Eastern
  Europe and Central Asia. It sometimes writes nothing for a short message: tinyasr transcribes it then.

The same 60 Italian sentences of FLEURS, and 60 of each of two sets of spontaneous speech
([MInDS-14](https://huggingface.co/datasets/PolyAI/minds14) and [mTEDx](https://huggingface.co/datasets/deepdml/mtedx)),
whose references have mistakes too:

| Wrong words | Cohere Nano | GigaAM v2 | Parakeet |
| --- | --- | --- | --- |
| Clean | 1.3% | 1.3% | 2.2% |
| Faster, with noise | 3.2% | 3.2% | 5.4% |
| Joined into long messages | 1.7% | 1.7% | 2.2% |
| Phone calls | 9.0% | 9.7% | 10.5% |
| Talks | 16.6% | 15.9% | 16.5% |

In silence and in some noises Cohere writes sentences that nobody said. It is not sure of them, so they are left out.

| Part | Role |
| --- | --- |
| `CohereEngine`, `GigaamEngine` | Turn the tokens of the models into words |
| `CohereAlignment` | Finds when each word was said. A port from [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT) |
| `native/onnx-asr` | Runs the models with the ONNX Runtime of Parakeet, like onnx-asr, whose author converted them |

The rest is the one of Parakeet, so the patch brings that one too. `native/build-parakeet.sh` also builds its library.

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
- If Parakeet, Cohere Nano or GigaAM is the provider and its model was already downloaded, it transcribes the recording
  again when it is paused and
  before the text is sent. The text is replaced, unless the user edited it. If it takes too long (8 seconds and a fifth of
  the recording), the text of tinyasr is sent.
- It can be turned off in the WhatsPosed settings, with the other ones of the transcription.

How it works, in `extensions/whatsposed/.../live/`:

| Part | Depends on |
| --- | --- |
| `RecorderHook` | `OpusRecorder` of WhatsApp: `start`, `pause`, `stop`, `freeNative` |
| `MicrophoneCapture` | Nothing: a second `AudioRecord`, because WhatsApp records with native code |
| `TranscriptWindow` | The ids of the recording bar of WhatsApp, such as `voice_note_cancel_btn_v2` |
| `WhatsPosedBridge` | Classes of WhatsPosed, by reflection; the patch checks that they exist |
| `SecondPass` | `SpeechClient` |
| `TinyAsrLive` | `native/live_jni.cpp`, built into `libtinyasr_jni.so` by `native/build.sh` |

The names of WhatsApp were checked in version 2.27.1.71. Errors are in the log with the tag `LiveTranscription`.

## WhatsPosed: listen from the transcript

A tap on a sentence in the transcript of a voice message plays that sentence, with the player of WhatsApp. It
can be turned off in the WhatsPosed settings, with the other ones of the transcription.

- It works with every provider, but only for the messages transcribed after adding the patch: the times of the words are
  saved when they are transcribed. Other transcripts, links and the selection of messages work as before.
- In a sentence longer than 10 seconds, it starts closer to the word that is tapped.
- The sentence lights up while it is touched and until it ends, then the message is paused: the button of WhatsApp goes on
  from there. If the message is scrolled out of the screen, it does not stop at the end of the sentence.
- The colour is the main colour of WhatsApp or of the theme of WhatsPosed.

How it works, in `extensions/whatsposed/.../replay/`:

| Part | Depends on |
| --- | --- |
| `WordTimes`, `SavedWordTimes` | The "words" of the providers. They are in a database of their own, with the hash of the transcript and not its text |
| `VoiceReplay` | `VoiceMessages` of the summaries, to find the transcript in a row. The id `action_mode_bar`, to know if messages are being selected |
| `SentenceHighlight` | Nothing: it is drawn over the text, which is not changed |
| `VoicePlayer` | The ids `control_btn` and `conversation_row_audio_player_view`, and a `SeekBar` in the player. They are touched like a finger would |

Errors are in the log with the tag `VoiceReplay`.

## WhatsPosed: uncertain words

The words in the transcript of a voice message that may be wrong have a wavy grey underline. They do nothing else: a tap on
them works as on the rest of the transcript. It can be turned off with the other transcription settings of WhatsPosed.

- It works with the models on the device and AssemblyAI, which tell how sure they are of each word. Groq does not.
- Only for the messages transcribed after adding the patch.
- An engine can be sure of a wrong word, and unsure of a right one. These are the words of 40 Italian sentences read by
  two synthetic voices, compressed like voice messages. Real voices can be different, and AssemblyAI was not measured.

| | Words underlined | Of them, wrong | Mistakes that are underlined |
| --- | --- | --- | --- |
| Parakeet, clean | 4% | 62% | 44% |
| Parakeet, faster with noise | 12% | 65% | 54% |
| tinyasr, clean | 5% | 44% | 27% |
| tinyasr, faster with noise | 10% | 58% | 38% |

`UncertainWords` finds them in the chat, `WavyUnderline` draws the wave and `TranscriptModel.sureFrom` has the limits. They
are saved with the times of the words, see above. `native/tinyasr/word-probability.patch` makes tinyasr tell its
probabilities. Errors are in the log with the tag `UncertainWords`.

## WhatsPosed: unread messages summary

Select a chat that shows the number of unread messages in the list of WhatsApp, then ⋮ and "Summarize unread messages".
The summary appears in a window above the list. It uses the model chosen for the voice message summaries.

- The chat is not opened, and its messages are only read from the database of WhatsApp: they stay unread.
- The item is only there if one chat is selected. Chats marked as unread by hand have no number, so they are left out.
- Only text is read for now, with the captions. The window tells how many voice messages and others were left out.
- The model is first asked which messages are only jokes, and then summarizes the others: Gemma 4 E4B up to 100
  messages, Gemma 4 E2B up to 15. Otherwise it reads all of them at once, and can tell a joke as a fact.
- A message with a question, a time or an amount is never left out as a joke: small models take some of them for jokes.
- If there is more text than the model can read at once, it is summarized in parts, and then the parts together.

How it works, in `extensions/whatsposed/.../unread/`:

| Part | Depends on |
| --- | --- |
| `ChatMenu` | The ids `action_mode_bar` and `action_mode_close_button`, and the names of the activities with the list. A hook of `setShowAsAction` keeps the item out of the bar |
| `ChatSelection` | The field with the selected chats in `ConversationsFragment`, found by following the objects from the menu, because most names change with every version |
| `UnreadMessages` | The tables `chat`, `message`, `jid` and `jid_map` of `msgstore.db` |
| `Contacts` | `WaContactWpp` of WhatsPosed; the patch checks that it exists |

Errors are in the log with the tag `UnreadSummary`, with the path to the selection the first time it is found.

## Hinge: profile history

Adds a button above "save for later" in Discover. It opens the profiles that were shown before, the last one first,
with their name and first photo. A profile opens as in Discover but without the like buttons, and says whether it was
liked. If a message was written with the like, it is shown too, with the photo or the answer that it is about.

- Hinge verifies on its servers that the app is the original one, and may limit the account that uses a modified app.
- Patch the app with its splits (`.apkm`, `.apks`): Hinge does not start with the base APK alone.
- The history starts empty, and only has profiles shown by the patched app. It is in a database of its own on the
  device, never in a backup, and is deleted on logout.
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

Adds "Export chat" to the ⋮ menu of a chat. It saves that chat as a text file in `Download/Hinge`, which can then be
shared.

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
  on the device, never in a backup, and are deleted on logout.
- As above, Hinge may limit the account that uses a modified app.

`HingeDatabase` reads the database of Hinge, `StatsStore` keeps what it finds, `Stats` counts and `StatsDialog` shows it.
`StatsCheck` checks the counts. Errors are in the log with the tag `HingeStats`.

## 🛠️ Building locally

- Run `./gradlew buildAndroid` with the Android SDK installed.
- The patches file is `patches/build/libs/patches-*.mpp`. Use it with
  [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) like any other.
- `native/build.sh` rebuilds the bundled native libraries. It is only needed when `native/` changes, and also needs
  the NDK, CMake and Rust.

Releases are made by `release.yml`: `feat:` and `fix:` commits pushed to `dev` make a pre-release, and to `main` a
stable release.

## 📜 License

[GNU General Public License v3.0](LICENSE), see also [NOTICE](NOTICE). tinyasr is under the license in
[its folder](native/tinyasr/rust/LICENSE).

## WhatsPosed: voice message summary

Adds two round buttons at the right of the bubble of voice messages, or at its left in those that you sent: the first
transcribes, the second summarizes, and transcribes first if needed. If WhatsApp has an unknown layout, a "Summarize"
button is shown below long transcripts instead. The summary is written on the device by the model chosen in the
WhatsPosed settings, where those on the GPU and those on the CPU are in two lists. It
works with every transcription provider and needs the "tinyasr transcription" patch.

- No model is chosen at first, so the buttons are not shown. After choosing one, restart WhatsApp.
- The "Summaries" switch turns off these summaries and those of the unread messages, and keeps the model.
- The model is downloaded over Wi-Fi the first time, after a confirmation. Only one is kept: the old one is deleted when
  the new one is ready, or when "None" is chosen.
- Two settings choose when the model is loaded and when it leaves the memory. It is loaded when a summary is asked for
  (at first), when WhatsApp opens, or when a chat shows a voice message without a summary. It is closed right after the
  summary (at first, 10 seconds later, to ask for another one), 5 minutes after it, 5 minutes after leaving WhatsApp, or never, until the
  process of WhatsApp ends. Android can always close it when it needs memory.
  With "Save battery", it is not loaded early if the battery is low.
- The length of the summaries can be chosen. The arrow in the corner of a summary writes another one.
- Long voice messages can be summarized without asking, from 1, 2 or 5 minutes: only those received in the last 2 days,
  when they are on the screen, one at a time.
- "Transcribe" and "Transcribing…" of WhatsApp are hidden where the buttons and the panel already say it.
- Tap the second button again while it works to stop it. Hold a finished summary to copy it.
- The transcript is shown whole in a panel like the one of the summary, and the text of WhatsApp is hidden, so there is
  nothing to expand. Links and phone numbers in it cannot be tapped.
- The summary takes the place of the transcript. After that, the first button shows or hides the transcript, and the
  second the summary. The icon of what is shown is crossed out.
  The latest 1000 summaries are saved in the private files of WhatsApp, not in its backups. Choose another model to
  summarize a message again.
- With the "Accelerated GPU" setting, a small model that comes with the main one drafts the words, and the main one checks
  them: the summary is as good, and written faster on some phones but slower on others. So it is off at first. If it does
  not work on a phone, it is turned off by itself.
- If a summary of voice messages or of a chat has a number, a time or a name that is not in the text, it is written
  again once. What is still not there is marked with "(?)". It knows the numbers in Italian and English words. It cannot
  tell if two right details were swapped.
- The "Summary details" setting shows below each summary the model, the processor and the time it took.
- Only for arm64 processors with dot product instructions (most phones since 2019).

| Part | Role |
| --- | --- |
| `SummaryModel` | The list of models: files, hashes and chat formats |
| `SummaryModelSetting` | The choice of the model in the settings |
| `SummaryPrompt` | What the model is asked |
| `FactCheck` | Finds the numbers, times and names of a summary that are not in the text |
| `VoiceSummary`, `MessageButtons`, `VoiceMessages` | The buttons and the summary, in WhatsApp |
| `Typewriter` | Shows the words at a steady pace, because they arrive in bursts |
| `SavedSummaries` | The latest summaries, to show them again when WhatsApp is restarted |
| `LongMessages` | Which messages are summarized without asking |
| `ModelMemory` | When the model is loaded and closed |
| `SummaryClient`, `SummaryService` | The model runs in a process of its own of the WhatsPosed app |
| `SummaryEngine`, `LlamaEngine`, `LiteRtEngine` | How a model runs: with llama.cpp on the processor, or with LiteRT-LM on the GPU |
| `GpuState` | Remembers if the drafts or the GPU do not work on this phone, to go on without them |
| `ModelFiles` | Downloads and checks the models |
| `native/summary` | [llama.cpp](https://github.com/ggml-org/llama.cpp) and its JNI bridge |

[LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) by Google (Apache 2.0) runs the models for the GPU.
`native/fetch-litert.sh` downloads its libraries.

The libraries are not in git. Run `native/build-summary.sh` before building the patches; the release workflow does it.
To add a model, add it to `SummaryModel.kt` and its `summary_model_…` description to the strings. To remove one, move its file to
`removed` there, so that it is deleted from the phones. To update llama.cpp, change the commit
in `native/build-summary.sh`.
