# Offline Android architecture and update contract

## Ownership

| Area | Owner | Contract |
| --- | --- | --- |
| Stable model IDs, pins, starter archive manifests | hearth-core / StarterModels | Identity is independent of localized presentation; preserve installed IDs and hashes. |
| Model catalog and readiness | app / models / OfflineModelLibrary, OfflineModelGroup | A capability is translation, recognition, image OCR or read-aloud. Languages are attributes of a translation direction, never top-level capabilities. |
| Catalog UI | app / models / RecommendedDownloadsUi; settings model screens | Display catalog/readiness and enqueue selected IDs. No direct transfer or weight installation in views. |
| Transfer, validation, installation | app / downloads / FileDownloads, DownloadAssets, DownloadService | A single persistent queue with retry, verification, and reuse. |
| Direction selection and routing | hearth-core / OfflineTranslationRoutes; app / translation / InstalledTranslationModels | Discover already-installed models, resolve source and target, retain explicit platform/legacy choices, prefer the saved model where applicable. |
| Runtime adapters | common-jni / translation / Ct2RuntimeInput, Ct2TranslationSession, LocalTranslationSession | Own tokenizer protocol, native handle and cancellation, not UI or download policy. |
| Other capabilities | common-jni / speech; hearth-tts; app / ocr, voice | Independent engines and settings; do not cross-wire their models to text translation. |

Use these boundaries for later AI-assisted replacements: preserve public contracts and stable IDs, change one capability and its tests, and do not replace the other engines or theme.

## User flow

Settings → Choose models → select a capability and model → enqueue → download queue → verify/install → use the installed model in the relevant feature. The queue is the transfer/status page, not a second catalog. Installed translation packages are automatically available for compatible language directions even without a saved preferred model. The ordinary settings page is feature-first; format, benchmark, import and pipeline controls remain available under advanced options.

## Latin runtime compatibility

The shipped CT2 protocol 2 native library predates mode 6. The English-to-Latin manifest specifies mode 6, which requires the exact target prefix. Ct2RuntimeInput prepares a temporary tokenizer with a user-defined prefix and passes mode 0 to the native library. Existing weights and other verified files are hard-linked in a private session directory. Original package bytes, IDs and manifests are unchanged. Closing the session removes its temporary files. Host regression compares the actual Kotlin-derived tokenizer with the publisher's target-prefixed tokens. Equal-score segmentation ties can change subword boundaries; the regression requires the correct prefix and unchanged decoded content, and reports boundary differences separately. The underlying translation model is not retrained; its output quality varies.

## Release and update

Keep the previous QA application ID and signing certificate, increment versionCode, and use a separate release tag. Keep the original model stores, database and settings. Never uninstall to update a matching signed installation. Build Android source, verify package/ABI/version/certificate and new DEX, verify reused native payload hashes, then publish a draft with checksum and provenance. Verify remote asset digests before exposing the release.

For the prepared VPS worktree use scripts/release/android-vps-release.py; it requires the prior APK and the explicitly prepared SDK/Gradle/signing environment. The script validates the successful build and produces checksums and provenance for the release gate. Use the prepared Gradle command, then run scripts/release/publish-verified-android.py to upload the verified artifacts, reuse matching draft assets, validate remote SHA256 digests, and expose the release. Do not overwrite a published release. Run Android device smoke tests and lint when a suitable environment is available; the release record must distinguish host regression from device testing.
