# Hearth translation workspace

```mermaid
flowchart TD
    UI[TranslationWorkspacePanel / TypedTranslateScreen / TranslationWorkspaceBinding]
    Settings[Settings / language resource browser]
    UI --> Direction[WorkspaceInput / WorkspaceDirection]
    Direction --> Preferences[Language-scoped model choices]
    Preferences --> Registry[LanguageRegistry / ModelRegistry]
    Settings --> Registry
    Registry --> Router[CapabilityRouter / TranslationLanguagePlan]
    Router --> Resources[ResourceCoordinator / ResourceInventory]
    Router --> Tasks[TaskService / TaskQueue]
    UI --> Inputs[Microphone / camera / image / file]
    Inputs --> Tasks
    Captions[Live captions / screen reading] --> Tasks
    Tasks --> Lifecycle[EngineLifecycle]
    Lifecycle --> Adapters[Recognition / OCR / translation / speech adapters]
    Adapters --> Native[Platform runtimes and verified assets]
    Tasks --> UI
```

## Actual implementation entry points

- Both panels: `WorkspaceInput` and `WorkspaceDirection` determine the active input, revision and language direction. Android `TypedTranslateScreen` and desktop `TranslationWorkspaceBinding` consume them.
- Language resources: `TranslationLanguagePlan` includes explicit directional model preferences in a joint acquisition plan. `ResourceCoordinator` admits deduplicated transfers. A missing chosen model remains missing, even if an alternative is installed.
- Microphone: Android ConversationController / CaptionSpeechAdapter; desktop DesktopWorkspaceController / HearthPipeline.
- Camera and images: Android CameraTranslateScreen / CameraOcrController. Desktop panel calls DesktopMediaDecoder.capturePhoto (Media Foundation or AVFoundation), then DesktopOfflineProviders.recognizeFile. Both file providers reuse OfflineTaskService. OCR choices belong to the panel language.
- Files: text enters the workspace directly, known image/audio formats use recognition; extensions stay an advanced file-task entry.
- Live captions and screen reading retain platform capture and display ownership, sharing translation execution and engine lifetime.
- Speech output: VoicePlayer / DesktopVoiceCache / TaskService.synthesize.
- Appearance: original author theme primitives and INK default are restored. Primary workspace and settings remain the two non-TV primary destinations; original TV controls retain their specialized navigation.

The generated feature atlas contains actual compiled JVM call sites and source ownership; the native include graph is not a native runtime trace. Desktop native camera source and build integration are present, but Windows/macOS SDK compilation and device capture are not verified on the authorized Debian VPS. No new installation package or production release is made here.
