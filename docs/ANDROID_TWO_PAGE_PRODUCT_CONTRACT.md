# Hearth Android two-page product contract

## 当前交互 · 2026-12-14

首页保留翻译、设置。原文选区决定当前操作对象，整篇译文独立保留。输入期间缺少模型时在原位提供准备入口。选词后出现分析操作，读音和释义靠前，替换操作标明作用，更多读音、词形和来源按需展开。资源准备在同一处显示释义语言、内置文件、实际下载量和授权。设置按语言与模型、下载、应用程序分组。

下方为双页面目标规范。当前各功能的入口见[交互与代码对照](#工作区交互与代码对照)，与[工作区代码架构](LANGUAGE_WORKSPACE_ARCHITECTURE.md#工作区交互与代码对照)一起从[产品清单](../scripts/architecture/product-features.json)更新。各项验收进展见[阶段检查点](HEARTH_STAGE8_CHECKPOINT.zh-CN.md)。

## Main navigation
Exactly two top-level destinations: Translation and Settings. No separate main
navigation destinations for conversation, camera, captions, files, history or models.
The Translation workspace is two natural source/result panels, not a row of mutually exclusive modes. Text entry, microphone, camera and attachment are composable input operations. A rotation icon on the upper panel changes its orientation in place; both language directions can be used while facing each other. Image recognition and file input return to the same translation flow. Screen reading is a separate overlay/real-time operation, live captions a separate capture operation. Retain the full conversation history workspace as a contextual action.
History is a contextual action. Android permission activities and overlays are
platform surfaces, not extra main navigation destinations. Existing deep links
map to the corresponding mode or nested resource view. Preserve the Hearth theme,
app identity, saved state and resource IDs.

## Translation workspace
Top: source/result panel language selection and direction swap.
Middle: original and result with compact icon actions for microphone, camera, attachments, playback, copy and flip. Microphone and OCR input feed the same translation task. Screen reading and live captions open as contextual running operations, not peer navigation tabs.
Bottom: Translation / Settings. Preserve drafts when switching modes.
No permanent model-family controls, setup wizard, or generic explanation cards
in the normal workspace. Source selection for OCR/ASR uses declared capabilities
and is not restricted to installed models; language detection is offered only
when the selected pipeline really supports it.

## Contextual language and capability picker
The picker owns selection of source/target language, compatible models, preparation
and switching. Search all catalog-supported languages, including not downloaded.
Each compact row: language, readiness, actual additional download size if known,
selection or download affordance. Show selected, ready, downloading, verification,
installation, paused, failed, incompatible and unsupported as distinct states.
Expand a row to compare compatible engines/models, direct vs pivot route,
additional bytes, installed and selected status. Offer automatic recommended
choice and explicit manual choice in the same view. No model-library detour.
A selected language can remain selected while resources are prepared.
Show exact missing capabilities and dependencies (translation, OCR, speech
recognition, voice), separately label optional TTS. Queue downloads inline;
show progress and retry there, enable the task only when mandatory resources
are actually installed and ready. Never silently change another workspace's
engine preference or language. Returning preserves input and selection.

## Settings root: exactly three sections
1. Models and language resources: compact installed/available summary and storage
   use, immediate resource management entry.
2. Downloads: active/queued/failed counts, real progress and immediate queue entry.
3. App settings: language and appearance shortcuts, other settings in secondary views.
No independent feature-setting directory, separate onboarding gateway, or repeated
model editor. Nested pages are not additional top-level navigation.

### Resource management
Default language-oriented view plus model-oriented view for technical management.
Filter by capability (translation / speech recognition / OCR / speech synthesis),
language, installed / not installed / incomplete. Search. Compact rows with name,
coverage, current state, additional bytes and one relevant primary action.
Expand details for family, format, provider, revision, dependencies, compatibility,
hash, license and technical tuning. Import and removal available here.
Selection mode supports select all eligible visible items, invert visible selection,
clear, and individual toggles. Selections outside the current filter remain visible
in the total selection count. Download action previews deduplicated physical
artifacts and dependencies, actual missing bytes, unknown size if applicable,
available storage, skipped installed/incompatible items. Never downloads merely
because a checkbox was toggled. Choose languages using the same capability planner
as the contextual picker. Multiple languages may share a single model; download
each artifact once. Uninstall is explicit and warns which language/function
coverage will be lost, especially shared resources.

### Downloads
First view: active/attention/completed filters, compact package rows, stage,
progress, transferred/total bytes and speed/ETA only when supported by telemetry.
Active row pause; paused row resume; failed row retry with actual error; installed
row reports readiness and optionally opens resource detail, never auto-activates.
Multipart dependencies grouped by package, file details collapsed.
Bulk select / select all eligible visible / invert / clear; bulk pause/resume/retry/
cancel and clear history where eligible. Distinguish deleting downloaded archives,
deleting queue records and uninstalling models. Destructive actions confirm
scope. Global pause/resume remain available without selection. Settings for
concurrency, backend, per-file connections, bandwidth, retry and destination
belong in a nested download-settings view; advanced diagnostics and transfer
results are not large permanent cards.

### App settings
First screen: interface language, theme and appearance (compact value rows).
Secondary: functional defaults, shortcuts, storage/data/history, advanced tools
and diagnostics. The feature workspace owns session-specific controls; global
defaults refer to the same settings contract. Engine tuning and compatibility
belong in model details or advanced settings. Extension administration is
advanced; file tasks remain in Translation.

## Layout and feedback
Use original Hearth typography, colors and touch targets. Compact 48–64 dp rows
where content fits; permit accessible wrapping and minimum touch areas. No
half-screen settings cards, repeated headings, empty decorative panels, or vague
descriptive paragraphs. A row shows what it is, current state/value, and available
action. Complex information expands only when requested. All controls have visible
state/result; disabled controls show why, failures show reason and recovery.
Use search, grouping and meaningful empty states. Preserve dynamic font sizing,
screen-reader semantics, and existing system permissions.

## Implementation ownership
Single capability/catalog/registry/download contract consumed by both contextual
pickers and resource management. Shared batch planning and queue state. Avoid
duplicating model-specific configuration inside translation, OCR, conversation or
caption UI. Selection is separate from preparation, installation and activation.
Existing native engines and model IDs retained; map legacy routes to nested
destinations, migrate preferences without deleting data.

## Acceptance
Two top-level destinations in normal phone UI; all existing modes reachable.
Select an uninstalled language, compare models, queue dependencies, monitor and
retry in place, return to same input, execute after readiness. Repeat for OCR,
ASR and TTS. Batch all/invert respects filter and eligibility, deduplicates shared
dependencies, previews actual missing transfer. Test pause/resume/retry, cancellation,
installation failures, shared-model removal, offline behavior, rotation/process
restore, accessibility, permissions, legacy routes and real Android execution.
This document is the revised target design, not evidence of implementation or
device acceptance.

<!-- HEARTH-PRODUCT-BEGIN -->
## 工作区交互与代码对照

从 [产品功能清单](../scripts/architecture/product-features.json) 同步。[代码架构](LANGUAGE_WORKSPACE_ARCHITECTURE.md) 使用相同的功能编号。

本次跟踪 Android 167 个和桌面 179 个界面源文件。源码指纹 `eaa26c2af65790f4016bf651b19619b698b45626188839ff4dfc8a0b1b87826c`。

### workspace · 雙向翻譯工作區

在任一面板輸入。單詞和短語優先顯示詞義與讀音，句子和文章優先顯示譯文。缺少翻譯資源時保留原文，點選後才開啟準備頁。 全文翻譯執行中可取消，保留原文及已選片段，再次翻譯需明確操作。 全文翻譯執行期間可繼續獨立詞庫查詢，不另啟動互相競爭的原生推理。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[TranslateScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslateScreen.kt)

### recognition · 語音輸入

按任一面板麥克風，以該語言辨識，原文回填同一側，再走工作區翻譯。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[CompactResourceChoices](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceChoices.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopLanguageCapabilities](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageCapabilities.kt)

### voice · 朗讀與語音資源

按任一面板朗讀，依面板語言與已選語音合成並播放。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[CompactVoiceResources](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactVoiceResources.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopLanguageCapabilities](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageCapabilities.kt)

### face · 面對面與完整對話

手機上方面板翻轉180°，不改翻譯方向；可另外開啟保留完整對話的模式。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[TranslationWorkspacePanel](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspacePanel.kt)

### image · 相機／圖片 OCR

從面板開相機或匯入圖片，辨識文字後回填原面板。

- Android · [CameraTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/camera/CameraTranslateScreen.kt)、[CameraOcrController](../app/src/main/java/com/sal7one/transiber/features/ocr/CameraOcrController.kt)
- 桌面 · [OfflineExtensionsDialog](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/models/OfflineExtensionsDialog.kt)、[DesktopOfflineProviders](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/files/DesktopOfflineProviders.kt)

### files · 檔案任務

文字直接讀入；其他支援格式走原生／外部提供者任務，可將文字結果回填。 辨識無文字或翻譯返回空白時標記對應階段失敗；重試僅執行未完成階段，保留已完成文字。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[OfflineExtensionsPanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/files/OfflineExtensionsPanel.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopWorkspaceInputs](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopWorkspaceInputs.kt)

### captions · 即時字幕

持續收音、辨識、翻譯及顯示字幕，保留可用的原文。

- Android · [CaptionHome](../app/src/main/java/com/sal7one/transiber/ui/continuous/captions/CaptionHome.kt)、[CaptionCaptureService](../app/src/main/java/com/sal7one/transiber/caption/CaptionCaptureService.kt)
- 桌面 · [CaptionsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/captions/CaptionsScreen.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)

### screen · 螢幕翻譯

以擷取畫面及 OCR 取得文字、翻譯並依區域顯示。

- Android · [ReadingOverlayService](../app/src/main/java/com/sal7one/transiber/reading/ReadingOverlayService.kt)、[ReadingContent](../app/src/main/java/com/sal7one/transiber/features/screen/ReadingContent.kt)
- 桌面 · [ReadingScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/reading/ReadingScreen.kt)、[DesktopReadingController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/reading/DesktopReadingController.kt)

### language · 語言與模型路由

語言目錄包含可取得模型，已安裝與否另外判定；以直接模型或中轉組合滿足方向。

- Android · [TranslationModelRegistry](../app/src/main/java/com/sal7one/transiber/platform/android/registry/TranslationModelRegistry.kt)、[TranslationLanguageSetup](../app/src/main/java/com/sal7one/transiber/platform/android/resources/TranslationLanguageSetup.kt)
- 桌面 · [DesktopLanguageResources](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageResources.kt)、[DesktopLanguageCapabilities](../desktop-data/src/main/kotlin/com/sal7one/hearth/desktop/data/DesktopLanguageCapabilities.kt)

### resources · 資源與批次下載

選語言和能力，先看釋義語言、授權與容量，再確認安裝。自動選詞典先匹配釋義語言，並補充已內建的讀音版。批次準備、更新與單語言準備共用資源規劃；內建檔先驗證安裝，缺少的遠端檔案去重後進入下載佇列。 查詞與分析不要求生成式模型；AI 解釋單獨選擇並顯示模型名稱。 已完成的確定性查詢按實際資源身份變更刷新，保留原文、選區與譯文；不自動重跑生成式解釋。

- Android · [ModelsScreen](../app/src/main/java/com/sal7one/transiber/ui/resources/ModelsScreen.kt)、[CompactResourceLibrary](../app/src/main/java/com/sal7one/transiber/ui/resources/CompactResourceLibrary.kt)
- 桌面 · [ModelsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/models/ModelsScreen.kt)、[DesktopModelController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/resources/DesktopModelController.kt)

### settings · 設定與進階管理

手機保留翻譯和設定兩個入口。設定按語言與模型、下載、應用程式分組。管理頁多選跨篩選保留，移除操作確認範圍。下載佇列顯示進度與速度。清除已完成記錄會保留檔案，移除下載會刪除所選下載檔，兩者都保留已安裝模型。

- Android · [MainActivity](../app/src/main/java/com/sal7one/transiber/MainActivity.kt)、[AppNavigation](../app/src/main/java/com/sal7one/transiber/ui/AppNavigation.kt)
- 桌面 · [HearthDesktopRoot](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/HearthDesktopRoot.kt)、[TopBar](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/shell/TopBar.kt)

### theme · 原作者視覺元件

面板和操作元件沿用各平台的既有 Compose 主題與組件。

- Android · [AppDesign](../app/src/main/java/com/sal7one/transiber/ui/theme/AppDesign.kt)、[FeatureBackdrop](../app/src/main/java/com/sal7one/transiber/ui/theme/FeatureBackdrop.kt)
- 桌面 · [HearthTheme](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/theme/HearthTheme.kt)、[TranslationWorkspacePanel](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspacePanel.kt)

### history · 記錄及診斷

原有字幕歷史與效能工具保留在管理區，不增設主頁入口。

- Android · [CaptionHistoryScreen](../app/src/main/java/com/sal7one/transiber/ui/history/CaptionHistoryScreen.kt)、[CaptionHistoryRepository](../app/src/main/java/com/sal7one/transiber/platform/android/storage/history/CaptionHistoryRepository.kt)
- 桌面 · [CaptionsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/captions/CaptionsScreen.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)

### integration · 外部整合

保留原有桌面 loopback／OBS 與檔案提供者能力。

- Android · [OfflineExtensionsPanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/files/OfflineExtensionsPanel.kt)、[AndroidOfflineProviders](../app/src/main/java/com/sal7one/transiber/platform/android/extensions/AndroidOfflineProviders.kt)
- 桌面 · [IntegrationsScreen](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/integrations/IntegrationsScreen.kt)、[DesktopWorkspaceController](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceController.kt)

### selection · 選取、返回與局部翻譯

選取原文後分析、朗讀、翻譯或回到最近片段。父片段中的已對齊詞元提供選區證據，相同文字按位置區分，局部結果保留全文譯文。修改原文後舊請求失效。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TranslationWorkspacePanel](../app/src/main/java/com/sal7one/transiber/ui/workspace/TranslationWorkspacePanel.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)

### lexical · 詞典、音標、拼寫與詞形

查詞優先顯示參考語言的釋義。相同詞形與相容詞性的真實音標可合併，保留地區讀法及來源；詞性歧義、原形和當前讀音分開。拼寫候選可替換當前範圍，詞形表按原形翻頁。 句法推測原形僅供原句查詞，不算詞形收錄或拼寫正確證據；詞形保留實際來源。舊詞庫只在來源表明另一原形且同詞性原形具有完全相同范式表時排除重複反向索引，保留直接詞條。 詞形資源依實測原形覆蓋排序，拼寫候選保留詞庫真實大小寫。 先顯示有真實釋義的詞條；例句可完整展開，原形朗讀明確標示，逐詞釋義使用相同參考語言投影。 原文選詞的綜合查詞沿用相同原句原形證據，不把句法推測算成詞庫收錄；等待查詞資源的意圖可取消。 組合查詞只執行已安裝的獨立能力；詞典、詞形與拼寫各自記錄成功及失敗，部分完成不吞掉其他成功結果。

- Android · [WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[TypedTranslationController](../app/src/main/java/com/sal7one/transiber/features/workspace/TypedTranslationController.kt)
- 桌面 · [WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopWorkspaceTasks](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/features/workspace/DesktopWorkspaceTasks.kt)

### syntax · 逐詞與句法分析

點選有原文位置的句法詞元回查該處，保留父片段中的詞性、原形、依存關係與來源；相同文字不同位置分開。多詞合併表面形式只選取實際對齊範圍，不猜測子詞位置。英語複數名詞僅在模型版本、原文位置、詞性、數與原始分析均符合詞庫證據時校正原形，保留原始分析和校正來源。 組合分析只完成其中一部分時，分別顯示詞典與句法缺失資源及準備入口，不把缺資源當作詞庫未收錄。

- Android · [WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[SyntaxModelStore](../app/src/main/java/com/sal7one/transiber/platform/android/resources/SyntaxModelStore.kt)
- 桌面 · [WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopUdpipe](../desktop-runtime/src/main/kotlin/com/sal7one/common_jni/syntax/DesktopUdpipe.kt)

### understanding · 深入理解

主動要求解釋，按當前範圍引用上下文與已有證據。分項展示含義、語法、語氣及其他表達。 僅依使用者明確操作啟動 AI 解釋，不替代字典、讀音、拼寫或詞形的來源資料。 提示詞包含已取得的目標語釋義及有準確原文位置的逐詞詞典證據，不把未分義譯詞當作詞義。 參考詞典、分析或譯文改變時保留原生成結果並提示可重新生成，不自動調用生成模型。 Android 理解模型由既有工作區的原生准入與 EngineLifecycle 管理，同配置重用，切換、失敗、取消、離開及採集交接時釋放。

- Android · [WorkspaceLexicon](../app/src/main/java/com/sal7one/transiber/ui/workspace/WorkspaceLexicon.kt)、[AndroidUnderstandingTasks](../app/src/main/java/com/sal7one/transiber/platform/android/tasks/translation/AndroidUnderstandingTasks.kt)
- 桌面 · [WorkspaceLanguageResults](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/WorkspaceLanguageResults.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)

### document · 長文翻譯及段落

切換段落與子片段，保留全文。按運行庫能力計量提示、保留輸出預算並傳遞雙語上下文和術語。 原生路徑回報當前翻譯階段的已完成／總段數；段落失敗保留位置及原始原因，不發布不完整譯文。

- Android · [TypedTranslateScreen](../app/src/main/java/com/sal7one/transiber/ui/workspace/TypedTranslateScreen.kt)、[TypedTranslationController](../app/src/main/java/com/sal7one/transiber/features/workspace/TypedTranslationController.kt)
- 桌面 · [TranslationWorkspaceBinding](../desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui/screens/translate/TranslationWorkspaceBinding.kt)、[DesktopEngines](../desktop-runtime/src/main/kotlin/com/sal7one/hearth/desktop/runtime/DesktopEngines.kt)

<!-- HEARTH-PRODUCT-END -->
