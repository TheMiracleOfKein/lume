# Lume Translate 2.0.2

Reliability and thread-safety fixes for the offline translation add-on. Same language packs and API version as 2.0.0.

## Fixed

- **Pack deletion race**: `TranslateService.deletePair()` now runs `store.delete(pair)` on the single-threaded download executor after `engine.release(pair)` finishes, preventing an active download from concurrently writing `.part` or `ok` files into a deleted directory.
- **Progress calculation**: guarded download progress calculation when `total == 0`.
- **Engine shutdown**: `Engine.translate()` now checks `thread.isShutdown` and handles `RejectedExecutionException` before scheduling the idle unload task.
- **Native JNI hardening**: `bergamot_jni.cpp` now null-checks `FindClass` and deletes the local class ref in `throwJava()`, and null-checks `config` and `texts` arguments in `load()` and `translate()`.

## Updating

- Install over 2.0.0 or 2.0.1 (from Lume's translation sheet or by hand). Downloaded language packs are kept.
- Signed with the same key as Lume.
