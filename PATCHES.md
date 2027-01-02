# Patches

> Generated from `patches-list.json` — **v1.11.0-dev.34** (`dev`) · **20 patches** across **3 apps** · back to [README](README.md)

---

## Hinge (co.hinge.app)

**Supported versions:** `10.16.0`

| Patch | Details |
|---|---|
| **Download photos** | Adds a button next to the like button of each photo and video in Discover, and to those of the profiles in chats and "Profile history", to download it to the gallery. Hinge may detect a modified app and limit the account. |
| **Export chats** | Adds "Export chat" to the menu of a chat, to save it as text in Download/Hinge. Only the messages that Hinge has on the device are exported. Hinge may detect a modified app and limit the account. |
| **Profile history** | Adds a button above "save for later" that shows the profiles seen before in Discover, and whether they were liked and with what message. The history stays on the device and is deleted on logout. Hinge may detect a modified app and limit the account. |
| **Profile statistics** | Adds a button above your own profile that shows when you receive likes, how many people reply to you, and which photos and prompts bring matches. The statistics stay on the device and are deleted on logout. Hinge may detect a modified app and limit the account. |

---

## WhatsPosed (io.github.cq61tech.whatsposed)

| Patch | Details |
|---|---|
| **Cohere and GigaAM transcription** | Adds two transcription providers that work on the device and make fewer mistakes than Parakeet: Cohere Transcribe 2 Nano (490 MB, 14 languages) and GigaAM Multilingual v2 (800 MB, 21 languages). The model is downloaded after choosing it. Needs a 64-bit phone. |
| **Listen from the transcript** | A tap on a sentence in the transcript of a voice message plays that sentence. Works with every transcription provider, for the messages transcribed after adding it. |
| **Live transcription while recording** | While a voice message is being recorded in WhatsApp, shows its text in a small window, with buttons to send it as text instead and to choose the language. It uses the transcription provider selected in WhatsPosed. |
| **Parakeet transcription** | Adds Parakeet by NVIDIA as a transcription provider: it works on the device like tinyasr, and makes fewer mistakes, but its model is larger (670 MB, downloaded after choosing it). Knows 25 European languages. Needs a 64-bit phone. |
| **Underline uncertain words** | Underlines the words in the transcript of a voice message that may be wrong. Works with the models on the device and AssemblyAI, for the messages transcribed after adding it. |
| **Unread messages summary** | Adds "Summarize unread messages" to the menu of a chat selected in the list of WhatsApp, if it shows the number of unread messages. The text messages are summarized on the device, without opening the chat, by the model chosen for the voice message summaries. |
| **Voice message summary** | Adds two buttons next to voice messages, to transcribe them and to summarize them on the device. The model is chosen in the settings of WhatsPosed and downloaded the first time (0.5 to 5 GB). Needs a 64-bit phone with at least 4 GB of memory, or 8 GB for the best model. |
| **tinyasr transcription** | Adds tinyasr as a transcription provider: voice messages are transcribed on the device, with no API key and without sending the audio anywhere. |

---

## WhatsPosed Business (io.github.cq61tech.whatsposed.w4b)

| Patch | Details |
|---|---|
| **Cohere and GigaAM transcription** | Adds two transcription providers that work on the device and make fewer mistakes than Parakeet: Cohere Transcribe 2 Nano (490 MB, 14 languages) and GigaAM Multilingual v2 (800 MB, 21 languages). The model is downloaded after choosing it. Needs a 64-bit phone. |
| **Listen from the transcript** | A tap on a sentence in the transcript of a voice message plays that sentence. Works with every transcription provider, for the messages transcribed after adding it. |
| **Live transcription while recording** | While a voice message is being recorded in WhatsApp, shows its text in a small window, with buttons to send it as text instead and to choose the language. It uses the transcription provider selected in WhatsPosed. |
| **Parakeet transcription** | Adds Parakeet by NVIDIA as a transcription provider: it works on the device like tinyasr, and makes fewer mistakes, but its model is larger (670 MB, downloaded after choosing it). Knows 25 European languages. Needs a 64-bit phone. |
| **Underline uncertain words** | Underlines the words in the transcript of a voice message that may be wrong. Works with the models on the device and AssemblyAI, for the messages transcribed after adding it. |
| **Unread messages summary** | Adds "Summarize unread messages" to the menu of a chat selected in the list of WhatsApp, if it shows the number of unread messages. The text messages are summarized on the device, without opening the chat, by the model chosen for the voice message summaries. |
| **Voice message summary** | Adds two buttons next to voice messages, to transcribe them and to summarize them on the device. The model is chosen in the settings of WhatsPosed and downloaded the first time (0.5 to 5 GB). Needs a 64-bit phone with at least 4 GB of memory, or 8 GB for the best model. |
| **tinyasr transcription** | Adds tinyasr as a transcription provider: voice messages are transcribed on the device, with no API key and without sending the audio anywhere. |

---
