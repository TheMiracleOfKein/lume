# Lume Translate 2.0.1

Reliability and safety fixes for the offline translation add-on. Same language packs and API version as 2.0.0.

## Fixed

- **Duplicate downloads**: starting a download that is already running now notifies the caller through `callback.onError(...)` instead of silently stalling.
- **Pack deletion**: `deletePair()` now cancels active downloads and waits for `engine.release(pair)` to finish on the engine thread before removing files, preventing races with an active model.
- **Shutdown cleanup**: `Engine.shutdown()` now cancels any pending idle-unload timer.
- **Native JNI hardening**: `bergamot_jni.cpp` adds null checks on handle/model pointers and JNI byte/object array allocations, plus a `responses.size() == count` bounds check.

## Updating

- Install over 2.0.0 (from Lume's translation sheet or by hand). Downloaded language packs are kept.
- Signed with the same key as Lume.
