# Hearth 实际架构

## android

```mermaid
flowchart TD
    CameraOcrController --> EngineLifecycle
    CameraOcrController --> TaskQueue
    CameraOcrController --> TaskService
    CameraOcrController --> TranslationTaskOwner
    CaptionEngineController --> CaptionSpeakerContract
    CaptionEngineController --> CaptionTranslationBridge
    CaptionEngineController --> EngineLifecycle
    CaptionEngineController --> TaskQueue
    CaptionEngineController --> TranslationTaskOwner
    CaptionTranslationBridge --> TaskQueue
    CaptionTranslationBridge --> TaskService
    CaptionTranslationBridge --> TranslationTaskOwner
    ConversationController --> CaptionEngineController
    ConversationController --> TaskService
    ConversationController --> TranslationTaskOwner
    HearthPipeline --> TaskQueue
    HearthPipeline --> TaskService
    ModelSourceBindings --> ModelBindingStore
    OfflineTaskService --> TaskService
    OfflineTaskSession --> OfflineTaskService
    OfflineTaskSession --> TaskQueue
    ResourceManager --> CapabilityRouter
    ResourceManager --> ModelSourceBindings
    ResourceManager --> ResourceCoordinator
    ResourceManager --> SpeechArtifactCatalog
    ResourceManager --> TranslationModelRegistry
    TaskService --> TaskQueue
    TranslationLanguagePlan --> CapabilityRouter
    TranslationModelRegistry --> CapabilityRouter
    TranslationTaskOwner --> EngineLifecycle
    TranslationTaskOwner --> TaskService
    TypedTranslationController --> TaskQueue
    TypedTranslationController --> TaskService
    TypedTranslationController --> TranslationTaskOwner
    VoicePlayer --> TaskQueue
    VoicePlayer --> TaskService
    WorkspaceSpeechRoutes --> CapabilityRouter
    WorkspaceSpeechRoutes --> ResourceManager
    WorkspaceSpeechRoutes --> SpeechArtifactCatalog
```

- 跨层循环: 0
- JNI 方法源代码映射: 201
- 详细功能路径: architecture-product/index.html

## desktop

```mermaid
flowchart TD
    DesktopEngines --> DesktopVoiceCache
    DesktopEngines --> EngineLifecycle
    DesktopEngines --> TaskService
    DesktopLanguageResources --> CapabilityRouter
    DesktopLanguageResources --> ResourceCoordinator
    DesktopLanguageResources --> TranslationLanguagePlan
    DesktopModelController --> DesktopLanguageResources
    DesktopModelController --> ResourceCoordinator
    DesktopOfflineProviders --> DesktopLanguageResources
    DesktopOfflineProviders --> DesktopModelController
    DesktopOfflineProviders --> DesktopReadingController
    DesktopOfflineProviders --> EngineLifecycle
    DesktopOfflineProviders --> OfflineTaskService
    DesktopOfflineProviders --> TaskService
    DesktopReadingController --> EngineLifecycle
    DesktopReadingController --> TaskQueue
    DesktopReadingController --> TaskService
    DesktopVoiceCache --> DesktopEngines
    DesktopVoiceCache --> EngineLifecycle
    DesktopVoiceCache --> TaskService
    HearthPipeline --> TaskQueue
    HearthPipeline --> TaskService
    OfflineTaskService --> TaskService
    OfflineTaskSession --> OfflineTaskService
    OfflineTaskSession --> TaskQueue
    TaskService --> TaskQueue
    TranslationLanguagePlan --> CapabilityRouter
```

- 跨层循环: 0
- JNI 方法源代码映射: 90
- 详细功能路径: architecture-product/index.html

