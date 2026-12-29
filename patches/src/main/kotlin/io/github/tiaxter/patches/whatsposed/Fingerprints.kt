package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

// WhatsPosed is shrunk but not obfuscated, so classes and methods are found by name. R8 can still inline private
// methods and change their parameters: only what survives in the release build is used here.

private const val AUDIO_TRANSCRIPT_CLASS =
    "Lcom/wmods/wppenhacer/xposed/features/others/AudioTranscript;"

/** The check that turns transcription off when the provider has no API key. */
internal object ApiKeyCheckFingerprint : Fingerprint(
    definingClass = AUDIO_TRANSCRIPT_CLASS,
    name = "doHook",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroid/content/SharedPreferences;"),
        string("transcription_provider"),
        methodCall(definingClass = "Landroid/text/TextUtils;", name = "isEmpty"),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
    )
)

/** Sends the audio to the provider: `transcribeAudio(File file, String provider)`. */
internal object TranscribeAudioFingerprint : Fingerprint(
    definingClass = AUDIO_TRANSCRIPT_CLASS,
    name = "transcribeAudio",
    returnType = "Lorg/json/JSONObject;",
    parameters = listOf("Ljava/io/File;", "Ljava/lang/String;"),
)

/** Sets up the screen that has the transcription settings. */
internal object MediaFragmentFingerprint : Fingerprint(
    definingClass = "Lcom/wmods/wppenhacer/ui/fragments/MediaFragment;",
    name = "onCreatePreferences",
    returnType = "V",
    filters = listOf(
        string("call_recording_settings"),
        methodCall(
            name = "findPreference",
            parameters = listOf("Ljava/lang/CharSequence;"),
            returnType = "Landroidx/preference/Preference;"
        ),
    )
)
