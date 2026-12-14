# Language workspace architecture

## 当前代码入口 · 2026-12-14

[交互规范](ANDROID_TWO_PAGE_PRODUCT_CONTRACT.md#工作区交互与代码对照)和本页的[交互与代码对照](#工作区交互与代码对照)共用[产品清单](../scripts/architecture/product-features.json)。下文记录原有架构边界。各端当前入口及函数以同步区为准。更新与检查命令见[架构工具](../scripts/architecture/README.md)。

选区身份由内容版本、范围和操作共同确定。等待资源和异步返回遵循工作区当前身份。资源准备沿用 ResourceCoordinator 和 ResourceManager，先匹配显式选项及释义语言，再复用可用文件。安装、授权、资源状态与队列共享原有库存，包内文件在完成安装前仍属待准备。

## Product boundary

Hearth has one content-centered workspace. Typed, captured, recognized and imported
text all enter as LanguageContent; translation, lookup, analysis, explanation and
reading are operations on that content. A word, phrase, sentence or document is
a presentation and execution-policy distinction, not a separate product or pipeline.
Automatic lookup is inexpensive and optional; translation never requires an
analysis or an instruction model. Explicit analysis and explanation preserve
existing translation.

## Ownership and dependency direction

    Android / desktop presentation
      -> existing workspace controller (user intent, capture/playback, persistence)
      -> LanguageWorkspace (shared content identity, operation admission,
                            independent result/status slots, stale-result rejection)
      -> TaskService / LanguageUnderstandingTask / DocumentTranslation
      -> existing CapabilityRouter + ResourceInventory
      -> platform adapters / EngineLifecycle / existing workload admission
      -> native engines and data

LanguageWorkspace is the shared content-task state owner, not a second model
registry, a resource downloader, or an engine scheduler. WorkspaceInput and
WorkspaceDirection still describe the editing panels; WorkspaceTask still binds
capture/voice provenance to the physical panel and edit revision. A content task
ticket binds a specific subject and operation attempt to the shared result state.
Platform controllers own physical jobs and release resources before starting an
incompatible workload. ResourceManager (Android) and the desktop resource
adapter expose descriptors and verified inventory, not user flows.

UI sends intents and observes results. It must not open lexicons, resolve an
inference route, call a native analysis function, or combine inference stages.
Presentation state (expanded rows, dialogs, history/draft persistence) does not
own task results. Capture and voice retain their existing platform owners.

## Content operations

The operation kinds are existing WorkspaceTaskKind values plus lookup, analysis
and understanding. Each has its own status and typed result. A new original or
target invalidates all content results; repeating a single operation supersedes
only its previous attempt. An old completion or failure cannot mutate a newer
subject or attempt. A completed translation survives analysis/explanation and
their failures. Explicit explanation consumes available evidence; it does not
implicitly run syntax/translation or force an absent resource to be installed.

The common execution entry uses existing task functions. Translation uses the
existing selected translation adapter and document policy. Lookup/analysis use
dictionary/morphology/syntax adapters. Explanation uses an understanding adapter
and already available evidence. Model identity and data readiness stay in the
existing capability and resource contracts. Resource absence/failure is a stage
outcome, never fabricated output.

## Integration order and acceptance

1. Establish the shared state and operation entry, including subject/attempt
   invalidation, independent results and cancellation tests.
2. Move Android workspace business execution out of Compose into its existing
   controller and platform adapter. Preserve capture, voice, history and draft
   behavior; no new navigation.
3. Bind desktop to the same state/operation entry and connect its existing
   platform adapters. Missing implementations are explicit gaps at this boundary,
   not reasons to create another desktop workflow.
4. Fill platform adapter gaps, complete resource lifecycle and real native
   builds, and verify end-to-end flows. No model or engine dictates product
   structure.

Architecture acceptance: both platforms route all content operations through
the common state/task boundary; changing text/languages rejects all stale work;
retrying or cancelling one operation cannot clear other completed results;
optional analyses do not block translation; UI imports no execution adapter;
existing capture/voice/streaming tasks keep their established contracts.

## Integration checkpoint

The shared task subject is a snapshot of the editor draft; panel editing and
draft persistence remain platform bindings, never a second owner of computed
results. Android submits translation and enrichment to LanguageWorkspace.execute.
Its older translation state is a compatibility projection; the screen reads
the shared operation results and statuses. Resource updates are observed by the
controller; the presentation only displays the shared resource projection.

Desktop retains its existing PipelineService/TaskService transport, launched
inside the common translation execution boundary. Enrichment uses that same
LanguageWorkspace operation entry with platform ports. The inventory projects
ready, needs-resources and unavailable states without creating another catalog.
A deferred intent is cancelled on edit or explicit cancellation. Failed
sub-stages retain diagnostics: a task with no successfully completed sub-stage
is FAILED, while a genuine empty lookup is COMPLETE.

The desktop and Android lexical data adapters now share one database schema,
catalog and lookup implementation. The desktop UDPipe runtime uses the pinned
Android JNI sources and the common CoNLL-U parser, verified against all ten
actual models via the desktop workspace controller. Desktop installation uses
the existing model library, with explicit per-pin license acceptance.

Qwen understanding is a separate capability, sharing the GGUF lifecycle rather
than becoming a translation provider. The common pin, JSON output contract,
desktop adapter and JNI object have been compiled; actual Qwen weights and the
fully linked updated llama runtime are still required for inference acceptance.
Document translation uses the same paragraph-preserving policy, context envelope,
native-token-limit retry and direct-HY-MT2 preference contract across platforms.
The actual desktop controller/pipeline is tested with a deterministic fixture;
real HY-MT2 inference and Windows/macOS packaging remain unverified.
These are implementation checkpoints, not completion of the delivery gates.

<!-- HEARTH-PRODUCT-BEGIN -->
## 工作区交互与代码对照

从 [产品功能清单](../scripts/architecture/product-features.json) 同步。[交互规范](ANDROID_TWO_PAGE_PRODUCT_CONTRACT.md) 使用相同的功能编号。

本次跟踪 Android 167 个和桌面 179 个界面源文件。源码指纹 `eaa26c2af65790f4016bf651b19619b698b45626188839ff4dfc8a0b1b87826c`。

### workspace · 雙向翻譯工作區

在任一面板輸入。單詞和短語優先顯示詞義與讀音，句子和文章優先顯示譯文。缺少翻譯資源時保留原文，點選後才開啟準備頁。 全文翻譯執行中可取消，保留原文及已選片段，再次翻譯需明確操作。 全文翻譯執行期間可繼續獨立詞庫查詢，不另啟動互相競爭的原生推理。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)、[TypedTranslationController](../app/src/main/java/com/sal7one/transiber/features/workspace/TypedTranslationController.kt)、[ConversationTranslatorSnapshot](../app/src/main/java/com/sal7one/transiber/platform/android/tasks/translation/ConversationTranslatorSnapshot.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)、[InstalledOfflineTranslator](../app/src/main/java/com/sal7one/transiber/platform/android/tasks/translation/InstalledOfflineTranslator.kt)、[WorkspaceInput](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceInput.kt)、[WorkspaceDirection](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceDirection.kt)、[TypedTranslationPreferences](../app/src/main/java/com/sal7one/transiber/platform/android/storage/translation/TypedTranslationPreferences.kt)、[WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[ProductFlowOwners](../app/src/main/java/com/sal7one/transiber/ui/workspace/ProductFlowOwners.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)、[WorkspaceResourcePlan](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceResourcePlan.kt)
  - 关键入口 · `TypedTranslationController.submit()`、`TypedTranslationController.cancelTranslation()`、`LanguageWorkspace.beginTranslation()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[TranslateScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslateScreen.kt)、[TranslationWorkspacePanel](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspacePanel.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)、[DesktopLanguageResources](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageResources.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)、[WorkspaceTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceTask.kt)、[WorkspaceInput](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceInput.kt)、[WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)、[WorkspaceResourcePlan](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceResourcePlan.kt)
  - 关键入口 · `TranslationWorkspaceBinding.rememberTranslationWorkspace()`、`LanguageWorkspace.beginTranslation()`

### recognition · 語音輸入

按任一面板麥克風，以該語言辨識，原文回填同一側，再走工作區翻譯。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[CompactResourceChoices](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceChoices.kt)、[WorkspaceSpeechRoutes](../app/src/main/java/com/sal7one/transiber/platform/android/registry/recognition/WorkspaceSpeechRoutes.kt)、[ConversationController](../app/src/main/java/com/sal7one/transiber/features/conversation/ConversationController.kt)、[SpeechArtifactCatalog](../app/src/main/java/com/sal7one/transiber/platform/android/registry/recognition/SpeechArtifactCatalog.kt)、[LocalWorkGate](../app/src/main/java/com/sal7one/transiber/platform/android/runtime/LocalWorkGate.kt)、[CaptionSpeechAdapter](../app/src/main/java/com/sal7one/transiber/platform/android/engines/recognition/CaptionSpeechAdapter.kt)
  - 关键入口 · `TypedTranslateScreen.startMic()`、`WorkspaceSpeechRoutes.resolve()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopLanguageCapabilities](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageCapabilities.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[DesktopAudio](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopAudio.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)、[DesktopWorkspaceTasks](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceTasks.kt)
  - 关键入口 · `DesktopWorkspaceTasks.microphone()`

### voice · 朗讀與語音資源

按任一面板朗讀，依面板語言與已選語音合成並播放。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[CompactVoiceResources](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactVoiceResources.kt)、[VoiceSettings](../app/src/main/java/com/sal7one/transiber/platform/android/storage/voice/VoiceSettings.kt)、[VoicePlayer](../app/src/main/java/com/sal7one/transiber/outputs/speech/VoicePlayer.kt)、[LocalVoiceFamilies](../app/src/main/java/com/sal7one/transiber/platform/android/registry/speech/LocalVoiceFamilies.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)
  - 关键入口 · `VoiceSettings.choiceForLanguage()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopLanguageCapabilities](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageCapabilities.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)、[DesktopWorkspaceTasks](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceTasks.kt)
  - 关键入口 · `DesktopWorkspaceTasks.read()`

### face · 面對面與完整對話

手機上方面板翻轉180°，不改翻譯方向；可另外開啟保留完整對話的模式。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)、[ConversationScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/conversation/ConversationScreen.kt)、[ConversationController](../app/src/main/java/com/sal7one/transiber/features/conversation/ConversationController.kt)、[ConversationStore](../app/src/main/java/com/sal7one/transiber/platform/android/storage/history/ConversationStore.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)
  - 关键入口 · `TranslationWorkspacePanel.TranslationWorkspacePanel()`、`ConversationScreen.ConversationScreen()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[TranslationWorkspacePanel](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspacePanel.kt)、[TranslateScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslateScreen.kt)、[HearthDesktopRoot](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/HearthDesktopRoot.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)
  - 关键入口 · `TranslationWorkspacePanel.TranslationWorkspacePanel()`

### image · 相機／圖片 OCR

從面板開相機或匯入圖片，辨識文字後回填原面板。

- Android · [CameraTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/camera/CameraTranslateScreen.kt)、[CameraOcrController](../app/src/main/java/com/sal7one/transiber/features/ocr/CameraOcrController.kt)、[CompactOcrResources](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactOcrResources.kt)、[ConversationTranslatorSnapshot](../app/src/main/java/com/sal7one/transiber/platform/android/tasks/translation/ConversationTranslatorSnapshot.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)
  - 关键入口 · `CameraTranslateScreen.recognizePhoto()`、`CameraOcrController.start()`
- 桌面 · [OfflineExtensionsDialog](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/models/OfflineExtensionsDialog.kt)、[DesktopOfflineProviders](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/files/DesktopOfflineProviders.kt)、[OfflineTaskSession](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskSession.kt)、[OfflineTaskService](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskService.kt)、[TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[ReadingScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/reading/ReadingScreen.kt)、[DesktopMediaDecoder](../desktop-media/src/main/kotlin/com/sal7one/hearth/desktop/media/DesktopMediaDecoder.kt)、[media_windows](../desktop-media/src/main/cpp/media_windows.cpp)、[media_macos](../desktop-media/src/main/cpp/media_macos.mm)、[camera_windows](../desktop-media/src/main/cpp/camera_windows.h)、[camera_macos](../desktop-media/src/main/cpp/camera_macos.h)、[WorkspaceLanguageResources](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResources.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)
  - 关键入口 · `ReadingScreen.ReadingScreen()`

### files · 檔案任務

文字直接讀入；其他支援格式走原生／外部提供者任務，可將文字結果回填。 辨識無文字或翻譯返回空白時標記對應階段失敗；重試僅執行未完成階段，保留已完成文字。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[OfflineExtensionsPanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/files/OfflineExtensionsPanel.kt)、[AndroidOfflineProviders](../app/src/main/java/com/sal7one/transiber/platform/android/extensions/AndroidOfflineProviders.kt)、[OfflineTaskSession](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskSession.kt)、[OfflineTaskService](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskService.kt)、[OfflineTaskContract](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskContract.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)
  - 关键入口 · `AndroidOfflineProviders.recognizeFile()`、`OfflineTaskService.recognizeFile()`、`OfflineTaskService.run()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopWorkspaceInputs](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopWorkspaceInputs.kt)、[OfflineExtensionsDialog](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/models/OfflineExtensionsDialog.kt)、[DesktopOfflineProviders](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/files/DesktopOfflineProviders.kt)、[OfflineTaskSession](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskSession.kt)、[OfflineTaskService](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskService.kt)、[DesktopMediaDecoder](../desktop-media/src/main/kotlin/com/sal7one/hearth/desktop/media/DesktopMediaDecoder.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)
  - 关键入口 · `DesktopWorkspaceInputs.text()`、`OfflineTaskService.recognizeFile()`、`OfflineTaskService.run()`

### captions · 即時字幕

持續收音、辨識、翻譯及顯示字幕，保留可用的原文。

- Android · [CaptionHome](../app/src/main/java/com/sal7one/transiber/ui/continuous/captions/CaptionHome.kt)、[CaptionCaptureService](../app/src/main/java/com/sal7one/transiber/caption/CaptionCaptureService.kt)、[CaptionEngineController](../app/src/main/java/com/sal7one/transiber/features/captions/CaptionEngineController.kt)、[CaptionTranslationBridge](../common-jni/src/main/java/com/sal7one/common_jni/translation/CaptionTranslationBridge.kt)、[CaptionOverlayWindow](../app/src/main/java/com/sal7one/transiber/ui/continuous/captions/CaptionOverlayWindow.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)、[CaptionSpeechAdapter](../app/src/main/java/com/sal7one/transiber/platform/android/engines/recognition/CaptionSpeechAdapter.kt)
  - 关键入口 · `CaptionHome.startSession()`、`CaptionCaptureService.startForegroundCapture()`
- 桌面 · [CaptionsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/captions/CaptionsScreen.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)
  - 关键入口 · `CaptionsScreen.CaptionsScreen()`

### screen · 螢幕翻譯

以擷取畫面及 OCR 取得文字、翻譯並依區域顯示。

- Android · [ReadingOverlayService](../app/src/main/java/com/sal7one/transiber/reading/ReadingOverlayService.kt)、[ReadingContent](../app/src/main/java/com/sal7one/transiber/features/screen/ReadingContent.kt)、[ReadingTranslationView](../app/src/main/java/com/sal7one/transiber/ui/continuous/screen/ReadingTranslationView.kt)、[CameraOcrController](../app/src/main/java/com/sal7one/transiber/features/ocr/CameraOcrController.kt)、[ConversationTranslatorSnapshot](../app/src/main/java/com/sal7one/transiber/platform/android/tasks/translation/ConversationTranslatorSnapshot.kt)、[TranslationTaskOwner](../common-jni/src/main/java/com/sal7one/common_jni/translation/TranslationTaskOwner.kt)
  - 关键入口 · `ReadingOverlayService.prepareSession()`
- 桌面 · [ReadingScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/reading/ReadingScreen.kt)、[DesktopReadingController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/reading/DesktopReadingController.kt)、[DesktopScreenReading](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/screen/DesktopScreenReading.kt)、[DesktopReadingService](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/reading/DesktopReadingService.kt)、[DesktopScreenCapture](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/platform/DesktopScreenCapture.kt)、[HearthPipeline](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/HearthPipeline.kt)
  - 关键入口 · `DesktopReadingController.readFrame()`

### language · 語言與模型路由

語言目錄包含可取得模型，已安裝與否另外判定；以直接模型或中轉組合滿足方向。

- Android · [TranslationModelRegistry](../app/src/main/java/com/sal7one/transiber/platform/android/registry/TranslationModelRegistry.kt)、[TranslationLanguageSetup](../app/src/main/java/com/sal7one/transiber/platform/android/resources/TranslationLanguageSetup.kt)、[LanguagePreparation](../app/src/main/java/com/sal7one/transiber/ui/resources/LanguagePreparation.kt)、[TranslationLanguagePlan](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/routing/TranslationLanguagePlan.kt)、[OfflineTranslationRoutes](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/OfflineTranslationRoutes.kt)、[ResourceManager](../app/src/main/java/com/sal7one/transiber/platform/android/resources/ResourceManager.kt)、[ModelDescriptor](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/registry/ModelDescriptor.kt)、[LanguageRegistry](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/registry/LanguageRegistry.kt)、[CapabilityRouter](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/routing/CapabilityRouter.kt)、[ResourceCoordinator](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceCoordinator.kt)、[TypedTranslationPreferences](../app/src/main/java/com/sal7one/transiber/platform/android/storage/translation/TypedTranslationPreferences.kt)、[CompactResourceChoices](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceChoices.kt)
  - 关键入口 · `TranslationLanguageSetup.plan()`
- 桌面 · [DesktopLanguageResources](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageResources.kt)、[DesktopLanguageCapabilities](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageCapabilities.kt)、[DesktopModelController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/resources/DesktopModelController.kt)、[TranslationLanguagePlan](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/routing/TranslationLanguagePlan.kt)、[OfflineTranslationRoutes](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/OfflineTranslationRoutes.kt)、[ModelDescriptor](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/registry/ModelDescriptor.kt)、[LanguageRegistry](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/registry/LanguageRegistry.kt)、[CapabilityRouter](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/routing/CapabilityRouter.kt)、[DesktopCapabilityInventory](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopCapabilityInventory.kt)、[WorkspaceLanguageResources](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResources.kt)、[ResourceCoordinator](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceCoordinator.kt)、[WorkspaceDirection](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceDirection.kt)
  - 关键入口 · `DesktopLanguageResources.prepareLanguage()`

### resources · 資源與批次下載

選語言和能力，先看釋義語言、授權與容量，再確認安裝。自動選詞典先匹配釋義語言，並補充已內建的讀音版。批次準備、更新與單語言準備共用資源規劃；內建檔先驗證安裝，缺少的遠端檔案去重後進入下載佇列。 查詞與分析不要求生成式模型；AI 解釋單獨選擇並顯示模型名稱。 已完成的確定性查詢按實際資源身份變更刷新，保留原文、選區與譯文；不自動重跑生成式解釋。

- Android · [ModelsScreen](../app/src/main/java/com/sal7one/transiber/ui/resources/ModelsScreen.kt)、[CompactResourceLibrary](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceLibrary.kt)、[ResourceManager](../app/src/main/java/com/sal7one/transiber/platform/android/resources/ResourceManager.kt)、[ResourceInventory](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceInventory.kt)、[ResourceBatch](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceBatch.kt)、[DownloadAssets](../app/src/main/java/com/sal7one/transiber/platform/android/resources/downloads/DownloadAssets.kt)、[FileDownloads](../app/src/main/java/com/sal7one/transiber/platform/android/resources/downloads/FileDownloads.kt)、[DownloadService](../app/src/main/java/com/sal7one/transiber/downloads/DownloadService.kt)、[DownloadsScreen](../app/src/main/java/com/sal7one/transiber/ui/resources/downloads/DownloadsScreen.kt)、[LocalModuleArchive](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/LocalModuleArchive.kt)、[LanguageBundlePreparation](../app/src/main/java/com/sal7one/transiber/ui/resources/LanguageBundlePreparation.kt)、[CompactResourceChoices](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceChoices.kt)、[LexiconResources](../app/src/main/java/com/sal7one/transiber/ui/resources/LexiconResources.kt)、[CompactDownloadQueue](../app/src/main/java/com/sal7one/transiber/ui/resources/downloads/CompactDownloadQueue.kt)、[ResourceCoordinator](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceCoordinator.kt)、[LanguagePreparationPlanner](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/resources/LanguagePreparationPlanner.kt)、[ResourceVersionUpdates](../app/src/main/java/com/sal7one/transiber/ui/resources/ResourceVersionUpdates.kt)、[WorkspaceResourcePlan](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceResourcePlan.kt)
  - 关键入口 · `ResourceManager.installLanguage()`、`ResourceManager.installBundledLanguageResource()`、`ResourceManager.prepareModels()`、`ResourceManager.enqueuePreparedModels()`、`ResourceManager.prepareLanguage()`、`FileDownloads.clearCompleted()`、`FileDownloads.remove()`、`LanguageBundlePreparation.LanguageBundlePreparation()`、`CompactDownloadQueue.CompactDownloadQueue()`、`LanguagePreparationPlanner.prepareLanguage()`、`WorkspaceResourcePlan.evidenceResources()`、`WorkspaceResourcePlan.changedEvidenceKeys()`
- 桌面 · [ModelsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/models/ModelsScreen.kt)、[DesktopModelController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/resources/DesktopModelController.kt)、[DesktopModelLibrary](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopModelLibrary.kt)、[ResourceBatch](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceBatch.kt)、[DownloadsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/downloads/DownloadsScreen.kt)、[LocalModuleArchive](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/LocalModuleArchive.kt)、[LanguageResourceBrowser](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/models/LanguageResourceBrowser.kt)、[DesktopCapabilityInventory](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopCapabilityInventory.kt)、[ResourceInventory](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceInventory.kt)、[WorkspaceLanguageResources](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResources.kt)、[ResourceCoordinator](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/resources/ResourceCoordinator.kt)、[LanguagePreparationPlanner](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/resources/LanguagePreparationPlanner.kt)、[WorkspaceResourcePlan](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceResourcePlan.kt)
  - 关键入口 · `DesktopModelLibrary.download()`、`LanguagePreparationPlanner.prepareLanguage()`、`WorkspaceResourcePlan.evidenceResources()`、`WorkspaceResourcePlan.changedEvidenceKeys()`

### settings · 設定與進階管理

手機保留翻譯和設定兩個入口。設定按語言與模型、下載、應用程式分組。管理頁多選跨篩選保留，移除操作確認範圍。下載佇列顯示進度與速度。清除已完成記錄會保留檔案，移除下載會刪除所選下載檔，兩者都保留已安裝模型。

- Android · [MainActivity](../app/src/main/java/com/sal7one/transiber/MainActivity.kt)、[AppNavigation](../app/src/main/java/com/sal7one/transiber/ui/AppNavigation.kt)、[settings_screen](../app/src/main/java/com/sal7one/transiber/ui/settings/settings_screen.kt)、[SettingsDirectory](../app/src/main/java/com/sal7one/transiber/ui/settings/SettingsDirectory.kt)、[settings_common](../app/src/main/java/com/sal7one/transiber/ui/settings/settings_common.kt)、[CompactResourceLibrary](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceLibrary.kt)、[CompactDownloadQueue](../app/src/main/java/com/sal7one/transiber/ui/resources/downloads/CompactDownloadQueue.kt)
  - 关键入口 · `AppNavigation.openSettingsRoot()`、`SettingsDirectory.settingsSearchMatches()`
- 桌面 · [HearthDesktopRoot](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/HearthDesktopRoot.kt)、[TopBar](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/shell/TopBar.kt)、[AppearanceScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/appearance/AppearanceScreen.kt)、[SettingsShell](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/settings/SettingsShell.kt)、[WorkspaceLanguageResources](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResources.kt)
  - 关键入口 · `HearthDesktopRoot.navigate()`

### theme · 原作者視覺元件

面板和操作元件沿用各平台的既有 Compose 主題與組件。

- Android · [AppDesign](../app/src/main/java/com/sal7one/transiber/ui/theme/AppDesign.kt)、[FeatureBackdrop](../app/src/main/java/com/sal7one/transiber/ui/theme/FeatureBackdrop.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)
  - 关键入口 · `AppDesign.HearthTheme()`、`FeatureBackdrop.glassPanel()`
- 桌面 · [HearthTheme](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/theme/HearthTheme.kt)、[TranslationWorkspacePanel](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspacePanel.kt)、[AppearanceScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/appearance/AppearanceScreen.kt)
  - 关键入口 · `HearthTheme.HearthTheme()`

### history · 記錄及診斷

原有字幕歷史與效能工具保留在管理區，不增設主頁入口。

- Android · [CaptionHistoryScreen](../app/src/main/java/com/sal7one/transiber/ui/history/CaptionHistoryScreen.kt)、[CaptionHistoryRepository](../app/src/main/java/com/sal7one/transiber/platform/android/storage/history/CaptionHistoryRepository.kt)、[BenchmarkRunController](../app/src/main/java/com/sal7one/transiber/features/benchmark/BenchmarkRunController.kt)、[BenchmarkRunService](../app/src/main/java/com/sal7one/transiber/benchmark/BenchmarkRunService.kt)
  - 关键入口 · `CaptionHistoryRepository.session()`
- 桌面 · [CaptionsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/captions/CaptionsScreen.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)
  - 关键入口 · `CaptionsScreen.CaptionsScreen()`

### integration · 外部整合

保留原有桌面 loopback／OBS 與檔案提供者能力。

- Android · [OfflineExtensionsPanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/files/OfflineExtensionsPanel.kt)、[AndroidOfflineProviders](../app/src/main/java/com/sal7one/transiber/platform/android/extensions/AndroidOfflineProviders.kt)、[OfflineTaskService](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskService.kt)
  - 关键入口 · `OfflineExtensionsPanel.OfflineExtensionsPanel()`
- 桌面 · [IntegrationsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/integrations/IntegrationsScreen.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[DesktopIntegrationServer](../desktop-integration/src/main/kotlin/com/sal7one/hearth/integration/DesktopIntegrationServer.kt)、[DesktopOfflineProviders](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/files/DesktopOfflineProviders.kt)、[OfflineTaskService](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/OfflineTaskService.kt)
  - 关键入口 · `DesktopIntegrationServer.start()`

### selection · 選取、返回與局部翻譯

選取原文後分析、朗讀、翻譯或回到最近片段。父片段中的已對齊詞元提供選區證據，相同文字按位置區分，局部結果保留全文譯文。修改原文後舊請求失效。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)、[WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[TypedTranslationController](../app/src/main/java/com/sal7one/transiber/features/workspace/TypedTranslationController.kt)、[WorkspaceSelection](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceSelection.kt)、[WorkspaceOperationKey](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceOperationKey.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)
  - 关键入口 · `TypedTranslationController.requestSelectionTranslation()`、`WorkspaceSelection.recent()`、`WorkspaceSelection.occurrence()`、`WorkspaceSelection.evidence()`、`LanguageWorkspace.selectPassage()`、`LanguageWorkspace.cancelPending()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[WorkspaceSelection](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceSelection.kt)、[WorkspaceOperationKey](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceOperationKey.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)
  - 关键入口 · `DesktopWorkspaceController.selectionTranslation()`、`WorkspaceSelection.recent()`、`WorkspaceSelection.occurrence()`、`WorkspaceSelection.evidence()`、`LanguageWorkspace.selectPassage()`、`LanguageWorkspace.cancelPending()`

### lexical · 詞典、音標、拼寫與詞形

查詞優先顯示參考語言的釋義。相同詞形與相容詞性的真實音標可合併，保留地區讀法及來源；詞性歧義、原形和當前讀音分開。拼寫候選可替換當前範圍，詞形表按原形翻頁。 句法推測原形僅供原句查詞，不算詞形收錄或拼寫正確證據；詞形保留實際來源。舊詞庫只在來源表明另一原形且同詞性原形具有完全相同范式表時排除重複反向索引，保留直接詞條。 詞形資源依實測原形覆蓋排序，拼寫候選保留詞庫真實大小寫。 先顯示有真實釋義的詞條；例句可完整展開，原形朗讀明確標示，逐詞釋義使用相同參考語言投影。 原文選詞的綜合查詞沿用相同原句原形證據，不把句法推測算成詞庫收錄；等待查詞資源的意圖可取消。 組合查詞只執行已安裝的獨立能力；詞典、詞形與拼寫各自記錄成功及失敗，部分完成不吞掉其他成功結果。

- Android · [WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[TypedTranslationController](../app/src/main/java/com/sal7one/transiber/features/workspace/TypedTranslationController.kt)、[LexiconStore](../app/src/main/java/com/sal7one/transiber/platform/android/resources/LexiconStore.kt)、[DictionaryTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/dictionary/DictionaryTask.kt)、[LexicalPronunciation](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/LexicalPronunciation.kt)、[SpellingTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/spelling/SpellingTask.kt)、[MorphologyTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/morphology/MorphologyTask.kt)、[LanguageDatabaseReader](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/resources/LanguageDatabaseReader.kt)、[LanguageUnderstandingTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/LanguageUnderstandingTask.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)
  - 关键入口 · `WorkspaceLexicon.WorkspacePronunciation()`、`DictionaryTask.lookup()`、`LexicalPronunciation.dictionaryReading()`、`LexicalPronunciation.pronunciationGroups()`、`LexicalPronunciation.dictionaryEntries()`、`SpellingTask.assess()`、`MorphologyTask.paradigm()`、`LanguageDatabaseReader.lookup()`、`LanguageDatabaseReader.ownsFormTable()`、`LanguageDatabaseReader.formBatch()`、`LanguageUnderstandingTask.definitionTexts()`、`LanguageUnderstandingTask.previewDefinition()`、`LanguageUnderstandingTask.executeAvailable()`、`LanguageWorkspace.lexicalResult()`、`LanguageWorkspace.withinCurrentLimits()`
- 桌面 · [WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopWorkspaceTasks](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceTasks.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)、[DictionaryTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/dictionary/DictionaryTask.kt)、[LexicalPronunciation](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/LexicalPronunciation.kt)、[SpellingTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/spelling/SpellingTask.kt)、[MorphologyTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/morphology/MorphologyTask.kt)、[LanguageDatabaseReader](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/resources/LanguageDatabaseReader.kt)、[LanguageUnderstandingTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/LanguageUnderstandingTask.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)
  - 关键入口 · `WorkspaceLanguageResults.WorkspacePronunciation()`、`DictionaryTask.lookup()`、`LexicalPronunciation.dictionaryReading()`、`LexicalPronunciation.pronunciationGroups()`、`LexicalPronunciation.dictionaryEntries()`、`SpellingTask.assess()`、`MorphologyTask.paradigm()`、`LanguageDatabaseReader.lookup()`、`LanguageDatabaseReader.ownsFormTable()`、`LanguageDatabaseReader.formBatch()`、`LanguageUnderstandingTask.definitionTexts()`、`LanguageUnderstandingTask.previewDefinition()`、`LanguageUnderstandingTask.executeAvailable()`、`LanguageWorkspace.lexicalResult()`、`LanguageWorkspace.withinCurrentLimits()`

### syntax · 逐詞與句法分析

點選有原文位置的句法詞元回查該處，保留父片段中的詞性、原形、依存關係與來源；相同文字不同位置分開。多詞合併表面形式只選取實際對齊範圍，不猜測子詞位置。英語複數名詞僅在模型版本、原文位置、詞性、數與原始分析均符合詞庫證據時校正原形，保留原始分析和校正來源。 組合分析只完成其中一部分時，分別顯示詞典與句法缺失資源及準備入口，不把缺資源當作詞庫未收錄。

- Android · [WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[SyntaxModelStore](../app/src/main/java/com/sal7one/transiber/platform/android/resources/SyntaxModelStore.kt)、[SyntaxTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/syntax/SyntaxTask.kt)、[SyntaxAlignment](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/syntax/SyntaxAlignment.kt)、[EwtPluralEvidence](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/syntax/EwtPluralEvidence.kt)、[LexicalTextAnalysis](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/LexicalTextAnalysis.kt)、[SyntaxAnalysis](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/SyntaxAnalysis.kt)、[WorkspaceSelection](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceSelection.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)、[WorkspaceResourcePlan](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceResourcePlan.kt)
  - 关键入口 · `WorkspaceLexicon.WorkspaceSyntax()`、`SyntaxTask.execute()`、`SyntaxTask.resolveLemmas()`、`SyntaxAlignment.attach()`、`WorkspaceSelection.occurrence()`、`WorkspaceSelection.evidence()`、`LanguageWorkspace.selectPassage()`、`LanguageWorkspace.execute()`、`WorkspaceResourcePlan.analysisComponents()`
- 桌面 · [WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopUdpipe](../desktop-runtime/src/main/kotlin/com/sal7one/common_jni/syntax/DesktopUdpipe.kt)、[SyntaxTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/syntax/SyntaxTask.kt)、[SyntaxAlignment](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/syntax/SyntaxAlignment.kt)、[EwtPluralEvidence](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/syntax/EwtPluralEvidence.kt)、[LexicalTextAnalysis](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/LexicalTextAnalysis.kt)、[SyntaxAnalysis](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/SyntaxAnalysis.kt)、[WorkspaceSelection](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceSelection.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)、[WorkspaceResourcePlan](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspaceResourcePlan.kt)
  - 关键入口 · `WorkspaceLanguageResults.WorkspaceSyntax()`、`DesktopUdpipe.analyze()`、`SyntaxTask.execute()`、`SyntaxTask.resolveLemmas()`、`SyntaxAlignment.attach()`、`WorkspaceSelection.occurrence()`、`WorkspaceSelection.evidence()`、`LanguageWorkspace.selectPassage()`、`LanguageWorkspace.execute()`、`WorkspaceResourcePlan.analysisComponents()`

### understanding · 深入理解

主動要求解釋，按當前範圍引用上下文與已有證據。分項展示含義、語法、語氣及其他表達。 僅依使用者明確操作啟動 AI 解釋，不替代字典、讀音、拼寫或詞形的來源資料。 提示詞包含已取得的目標語釋義及有準確原文位置的逐詞詞典證據，不把未分義譯詞當作詞義。 參考詞典、分析或譯文改變時保留原生成結果並提示可重新生成，不自動調用生成模型。 Android 理解模型由既有工作區的原生准入與 EngineLifecycle 管理，同配置重用，切換、失敗、取消、離開及採集交接時釋放。

- Android · [WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[AndroidUnderstandingTasks](../app/src/main/java/com/sal7one/transiber/platform/android/tasks/translation/AndroidUnderstandingTasks.kt)、[UnderstandingPrompt](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/UnderstandingPrompt.kt)、[UnderstandingOutput](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/resources/UnderstandingOutput.kt)、[UnderstandingTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/understanding/UnderstandingTask.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)
  - 关键入口 · `AndroidUnderstandingTasks.explain()`、`AndroidUnderstandingTasks.release()`、`UnderstandingPrompt.fit()`、`UnderstandingOutput.parse()`、`LanguageWorkspace.completedEvidence()`、`LanguageWorkspace.explanationEvidenceChanged()`
- 桌面 · [WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)、[UnderstandingPrompt](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/UnderstandingPrompt.kt)、[UnderstandingOutput](../hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/resources/UnderstandingOutput.kt)、[UnderstandingTask](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/understanding/UnderstandingTask.kt)、[LanguageWorkspace](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/LanguageWorkspace.kt)
  - 关键入口 · `WorkspaceLanguageResults.WorkspaceLanguageResults()`、`UnderstandingPrompt.fit()`、`UnderstandingOutput.parse()`、`LanguageWorkspace.completedEvidence()`、`LanguageWorkspace.explanationEvidenceChanged()`

### document · 長文翻譯及段落

切換段落與子片段，保留全文。按運行庫能力計量提示、保留輸出預算並傳遞雙語上下文和術語。 原生路徑回報當前翻譯階段的已完成／總段數；段落失敗保留位置及原始原因，不發布不完整譯文。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TypedTranslationController](../app/src/main/java/com/sal7one/transiber/features/workspace/TypedTranslationController.kt)、[TextTranslationChunks](../common-jni/src/main/java/com/sal7one/common_jni/translation/TextTranslationChunks.kt)、[DocumentTranslation](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/DocumentTranslation.kt)、[WorkspacePassage](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspacePassage.kt)
  - 关键入口 · `TextTranslationChunks.translateDocument()`、`DocumentTranslation.translateMeasured()`、`WorkspacePassage.split()`
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)、[DocumentTranslation](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/tasks/DocumentTranslation.kt)、[WorkspacePassage](../hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/workspace/WorkspacePassage.kt)
  - 关键入口 · `TranslationWorkspaceBinding.rememberTranslationWorkspace()`、`DocumentTranslation.translateMeasured()`、`WorkspacePassage.split()`

<!-- HEARTH-PRODUCT-END -->
