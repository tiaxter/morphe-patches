#!/usr/bin/env python3
"""Replaces the sources of tinyasr in native/tinyasr/rust with the latest ones, or with those of the commit given.

Prints the old and the new commit, or nothing if the code is the same. Then run native/build.sh. Needs git and cargo.
"""
import gzip
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request

UPSTREAM = "https://github.com/dkaraush/tinyasr"
RAW = "https://raw.githubusercontent.com/dkaraush/tinyasr"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUST = os.path.join(ROOT, "native/tinyasr/rust")
PATCH = os.path.join(ROOT, "native/tinyasr/word-probability.patch")
README = os.path.join(ROOT, "native/tinyasr/README.md")
MODELS = os.path.join(
    ROOT, "extensions/whatsposed/src/main/java/com/wmods/wppenhacer/xposed/utils/tinyasr/TinyAsrModels.kt")
CODE = ["src", "include", "Cargo.toml", "LICENSE"]


def read(path):
    with open(path, encoding="utf-8") as file:
        return file.read()


def write(path, text):
    with open(path, "w", encoding="utf-8") as file:
        file.write(text)


def update_models(commit, changed):
    """The sizes and hashes of the known models. Those of new languages have to be added by hand."""
    text = read(MODELS)
    for name in changed:
        file = os.path.basename(name).removesuffix(".gz")
        pattern = re.compile(rf'("{re.escape(file)}",\s*)\d+(,\s*)"[0-9a-f]{{64}}"')
        if not pattern.search(text):
            print(f"{name} is not in TinyAsrModels.kt", file=sys.stderr)
            continue
        with urllib.request.urlopen(f"{RAW}/{commit}/{name}", timeout=300) as response:
            data = response.read()
        gzip.decompress(data)
        digest = hashlib.sha256(data).hexdigest()
        text = pattern.sub(lambda m: f'{m[1]}{len(data)}{m[2]}"{digest}"', text)
    write(MODELS, text)


def main():
    old = re.search(r"at commit\s+`([0-9a-f]{40})`", read(README))[1]
    with tempfile.TemporaryDirectory() as clone:
        def git(*arguments):
            return subprocess.run(["git", "-C", clone, *arguments], check=True, stdout=subprocess.PIPE, text=True).stdout

        git("init", "-q")
        git("remote", "add", "origin", UPSTREAM)
        # Without the models, which are more than 1 GB
        wanted = sys.argv[1] if len(sys.argv) > 1 else "HEAD"
        git("fetch", "-q", "--depth", "1", "--filter=blob:none", "origin", old)
        git("fetch", "-q", "--depth", "1", "--filter=blob:none", "origin", wanted)
        new = git("rev-parse", "FETCH_HEAD").strip()
        if not git("diff", "--name-only", "--no-renames", old, new, "--", *CODE[:3]):
            return
        git("checkout", "-q", new, "--", *CODE)
        for name in CODE:
            target, source = os.path.join(RUST, name), os.path.join(clone, name)
            if os.path.isdir(target):
                shutil.rmtree(target)
                shutil.copytree(source, target)
            else:
                shutil.copyfile(source, target)
        # Made for the old sources: if it does not apply anymore, it has to be written again
        subprocess.run(["git", "apply", "--directory=native/tinyasr/rust", PATCH], cwd=ROOT, check=True)
        models = git("diff", "--name-only", "--no-renames", "--diff-filter=AM", old, new, "--", "models").split()

    manifest = os.path.join(RUST, "Cargo.toml")
    write(manifest, re.sub(r"(?m)^(license-file|readme)\s*=.*\n", "", read(manifest)))
    os.remove(os.path.join(RUST, "Cargo.lock"))
    subprocess.run(["cargo", "generate-lockfile", "-q"], cwd=RUST, check=True)
    if read(os.path.join(RUST, "Cargo.lock")).count("[[package]]") != 1:
        sys.exit("tinyasr now needs other libraries: native/tinyasr/CMakeLists.txt builds it offline")

    for path in (README, MODELS):
        write(path, read(path).replace(old, new))
    update_models(new, models)
    print(old, new)


main()
