# Lume Translate 2.0.3

Shutdown safety and UI polish for the offline translation add-on. Same language packs and API version as 2.0.0.

## Fixed

- **Service shutdown safety**: `TranslateService` now catches `RejectedExecutionException` across `download()`, `deletePair()`, and `translate()` when Binder calls race with `onDestroy()`.
- **Add-on activity**: `AddonActivity` now deletes installed language packs off the main thread and applies `displayCutout` insets on API 30+ so controls stay clear of camera cutouts in landscape.

## Updating

- Install over 2.0.0, 2.0.1, or 2.0.2 (from Lume's translation sheet or by hand). Downloaded language packs are kept.
- Signed with the same key as Lume.
