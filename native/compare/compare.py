#!/usr/bin/env python3
"""Counts the wrong words of two builds of tinyasr on Italian sentences of FLEURS, compressed like voice messages.

compare.py <old transcribe> <new transcribe> <model> <vad> <FLEURS directory with test.tsv and test/>
Prints a Markdown table, and ends with status 3 if the new one is clearly worse. Needs ffmpeg.
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import unicodedata

SENTENCES = 60
# Of the words. A few more or less are chance
TOLERANCE = 0.5


def words(text):
    text = unicodedata.normalize("NFKC", text).lower().replace("’", "'")
    return re.findall(r"[^\W_]+", text)


def distance(a, b):
    previous = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        row = [i]
        for j, y in enumerate(b, 1):
            row.append(min(previous[j] + 1, row[j - 1] + 1, previous[j - 1] + (x != y)))
        previous = row
    return previous[-1]


def ffmpeg(*arguments):
    subprocess.run(["ffmpeg", "-v", "error", "-y", *arguments], check=True)


def compress(source, target, *filters):
    """Through Opus and back, to 32-bit samples."""
    opus = target + ".ogg"
    ffmpeg("-i", source, *filters, "-ar", "16000", "-ac", "1", "-c:a", "libopus", "-b:a", "16k",
           "-application", "voip", opus)
    ffmpeg("-i", opus, "-f", "f32le", "-ar", "16000", "-ac", "1", target)


def sets(fleurs, work):
    """The files of each test, with what is said in them."""
    chosen = {}
    with open(os.path.join(fleurs, "test.tsv"), encoding="utf-8") as rows:
        for row in rows.read().splitlines():
            number, name, _, text = row.split("\t")[:4]
            path = os.path.join(fleurs, "test", name)
            # The same sentence is read by more people
            if len(chosen) < SENTENCES and number not in chosen and os.path.exists(path):
                chosen[number] = (path, text)
    clean, noisy, long = {}, {}, {}
    for i, (path, text) in enumerate(chosen.values()):
        target = os.path.join(work, f"clean{i}")
        compress(path, target)
        clean[target] = text
        target = os.path.join(work, f"noisy{i}")
        compress(path, target, "-f", "lavfi", "-i", f"anoisesrc=color=pink:amplitude=0.05:seed={i}:sample_rate=16000",
                 "-filter_complex", "[0]dynaudnorm=p=0.5,atempo=1.3,volume=0.5[s];"
                 "[s][1]amix=inputs=2:duration=first:normalize=0")
        noisy[target] = text
    files = list(clean)
    for start in range(0, len(files), 15):
        target = os.path.join(work, f"long{start}")
        with open(target, "wb") as output:
            for path in files[start:start + 15]:
                with open(path, "rb") as source:
                    output.write(source.read())
        long[target] = " ".join(clean[path] for path in files[start:start + 15])
    return {"Clean": clean, "Faster, with noise": noisy, "Joined into long messages": long}


def transcribe(program, model, vad, files):
    """The percentage of wrong words, and the seconds it took."""
    output = subprocess.run([program, model, vad, *files], check=True, capture_output=True, text=True).stdout
    wrong = total = seconds = 0
    for line in output.splitlines():
        name, batches, time = line.split("\t")
        decoder, heard, position = json.JSONDecoder(), [], 0
        while position < len(batches.rstrip()):
            batch, position = decoder.raw_decode(batches, position)
            heard += [word["text"] for word in batch]
            position += 1
        expected = words(files[name])
        wrong += distance(expected, words(" ".join(heard)))
        total += len(expected)
        seconds += float(time)
    return 100 * wrong / total, seconds


def main():
    old, new, model, vad, fleurs = sys.argv[1:]
    worse = False
    print("| Wrong words | Before | After | Time before | Time after |\n| --- | --- | --- | --- | --- |")
    with tempfile.TemporaryDirectory() as work:
        for name, files in sets(fleurs, work).items():
            before, slow = transcribe(old, model, vad, files)
            after, fast = transcribe(new, model, vad, files)
            worse |= after > before + TOLERANCE
            print(f"| {name} | {before:.1f}% | {after:.1f}% | {slow:.0f} s | {fast:.0f} s |")
    sys.exit(3 if worse else 0)


main()
