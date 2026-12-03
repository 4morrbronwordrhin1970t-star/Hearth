# Android navigation and configuration ownership

## Route tree (phone)
The existing Home, text translation, conversation, camera and captions workspaces stay intact.
There is exactly one global Settings screen (page 3), opened directly by the gear in simple/translation mode or the Settings tab in classic mode. No quick-settings sheet, full-settings gateway, or gear inside Settings descendants.

Settings
  - Text translation -> Models / Translation (offline); cloud connection editor only when enabled
  - Speech recognition -> Models / Speech (offline); cloud connection editor only when enabled
  - Camera and screen OCR -> Models / Camera
  - Read aloud -> Models / Voices (offline); cloud voice editor when enabled
  - Downloads -> persistent download queue, not a second catalog
  - Live captions -> session-specific overlay options, not global engine setup
  - Saved captions -> history and its own retention settings
  - App language, interface detail level -> inline preferences
  - Appearance and shortcuts -> dedicated preference pages
  - Advanced tools -> benchmark, preset onboarding, help and diagnostics

The local model library is one shared destination. Its capability tabs change content in place;
there must not be a tab which launches another settings page. Recommended is a single optional
quick-install list, not a prerequisite and not a second model editor. No repeated presets section
inside the Speech catalog. Model selection is an explicit action, independent of browsing.
Choosing a translation model in the ordinary library updates the shared typed/conversation
preference as well as the existing caption model selection; a scoped OCR chooser only updates OCR.

## Ownership rules
- Settings root is a directory and inline app preferences. It does not instantiate the caption
  pipeline, model catalogs, download manager, or another settings screen.
- Models owns installed/available model discovery, filters, download/import actions, explicit
  activation and technical details. Voices embeds its existing editor as a real tab.
- Downloads owns transfer progress, integrity, install and retry.
- Feature workspaces own language pairs, per-session toggles, capture and output. The caption
  overlay owns session translation/speech switches; those must not be duplicated in global settings.
- Onboarding/presets are optional setup tasks, never a required step between settings and a feature.
- Cloud editors, where supported, are separate purpose-specific editors; offline distribution
  must never expose a cloud gateway.
- Existing preference keys, model IDs, APK identity and signing are unchanged.

## Navigation contract
Global Settings opens at its root, not a previously nested page. Back from a settings child
returns to the same settings page and scroll state; Back from Settings returns to the originating
workspace or Home. Legacy page IDs remain accepted for external overlay shortcuts. Internal
local feature links go to the same model library with the corresponding category. Device/TV
policy still governs whether local models are available. No change to TV onboarding.

## Release gate
Test the actual navigation policy and route restoration on JVM, compile the Android APK, verify
same signer/package and higher versionCode. Exercise the Android instrumentation tests on a
disposable device when available; a compile or host route test is not a device UI test.
