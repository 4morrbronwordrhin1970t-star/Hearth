# Android workspace modules

- MainActivity / AppNavigation: two phone tabs, existing route IDs, nested operations, intent normalization and navigation state.
- TypedTranslateScreen / TypedTranslationController / TypedTranslationPreferences: source/result composition, direction and presentation state, automatic translation, capture handoff, native work lease and persisted language pair.
- ConversationController: existing conversation runtime plus transient recognition-only input. The transient workspace does not write conversation history.
- CameraTranslateScreen / OcrLanguageControls / CompactOcrResources: camera or imported image, compatible recognition resources, recognized-text handoff. Stop capture before returning text.
- OfflineExtensionsPanel: existing file task execution, optional attachment and text return. Preserve existing extension restrictions and supported formats.
- TranslationLanguagePlan / LanguagePreparation / CompactResourceChoices: compatible catalog models, missing-resource route calculation, contextual preparation, speech setup. Count a shared artifact once.
- CompactVoiceResources / VoiceSettings: contextual voice resource preparation and explicit voice selection.
- CompactResourceLibrary / ModelsScreen: compact language and model lists, capability filters, selection and batch planning; advanced model details remain secondary.
- CompactDownloadQueue / DownloadsScreen: shared durable download state, bulk operations and compact feedback; advanced configuration remains secondary.
- CompactSettingsRoot / SettingsScreen: resource and download entry points, app preferences, and secondary settings.
- Reading and caption packages: existing overlay and live capture operations, invoked contextually. They retain their own runtime and permission lifecycle.

Never implement a second downloader, silently install models on selection, or create mutually exclusive main navigation tabs for input techniques. Preserve saved language choices, model IDs, package identity, signature and original theme. Prefer shared planner and native work gate instead of duplicating execution logic.
