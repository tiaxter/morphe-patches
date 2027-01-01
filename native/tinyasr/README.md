# tinyasr

On-device speech recognition used by the "tinyasr" transcription provider.

- `rust/`: sources of https://github.com/dkaraush/tinyasr at commit
  `82df8aaa266baacd80f54f80459028dd24e55b31` (license in `rust/LICENSE`). Vendored instead of added as a submodule
  because the upstream repository carries more than 1 GB of models. `Cargo.toml` differs (the `license-file` and
  `readme` keys are removed), `Cargo.lock` is added and `word-probability.patch` is applied.
- `word-probability.patch`: adds to each word "p", the probability of its least sure token, which the library knows
  but does not tell.
- `tinyasr_jni.cpp`: JNI bridge for `TinyAsrNative.kt`.

Models are not in the APK: `TinyAsrStore.kt` downloads them. `TinyAsrModels.kt` lists those of the same commit
with their SHA-256; they are the fallback, certain to work with these sources. Unless the user turns it off,
newer models from the main branch are used when the library can load them (checked against the git hash that
GitHub lists). `native/update-tinyasr.py` updates the sources, and the commit and the hashes in `TinyAsrModels.kt`.
The "Update tinyasr" workflow runs it every week and opens a pull request.
