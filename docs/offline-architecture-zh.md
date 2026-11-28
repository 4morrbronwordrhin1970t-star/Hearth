# 离线运行架构

## 模块边界

- `hearth-core/commonMain`：平台无关的任务契约、语言能力、路由图和字幕流水线。它不访问文件系统、不知道 APK 或 EXE，也不直接加载 JNI。
- `hearth-core/jvmSharedMain`：数据模型包格式、独立引擎 IPC 协议、公共任务服务及工作区状态管理。Android 与 Windows 使用相同的请求校验和结果生命周期。
- Android：`InstalledTranslationModels` 从已安装的 CT2 / GGUF 模型构建能力图；`InstalledOfflineTranslator` 只管理当前模型的原生资源。独立引擎使用 Binder 服务；应用安装管理器提供发现能力。
- Windows：`DesktopModelController` 提供已校验模型的不可变任务快照；`HearthPipeline` 执行共享路由；`DesktopEngines` 仅执行一次具体推理。`DesktopExtensionRegistry` 保存已注册目录，`DesktopExtensionHost` 负责进程和文件边界。
- 两端 UI：显示模型能力、参数、进度和结果；选择平台文件或目录。不负责实现推理或决定语言中转路径。

## 翻译

模型声明可用语言方向。每次任务根据已安装模型生成有向图，优先直接翻译，其次选择最少步骤的真实可达路径。图中不写死拉丁语或英语，也不把多个模型的 JSON 塞入单个模型选项。原有模型选项仍只属于单个引擎。任务开始后冻结模型快照；已有用户设置与模型包格式不变。CT2 与兼容 GGUF 模型可共同参与调度。

## 统一离线文件和文本任务

原生引擎与独立插件共同实现 `OfflineProviderBinding`，不再为 APK、EXE 或特定模型编写各自的业务任务。模块边界如下：

- `OfflineTaskContract`：能力声明、请求、输出及任务类型。
- `OfflineProviderCatalog`：保存当前会话可见引擎与显式授权；自动翻译器由已授权引擎真实声明的语言方向构建，原生与外部引擎可共同参与共享路由。未声明具体方向的自定义操作可手动运行，不自动推断能力。
- `OfflineTaskService`：在开始推理前校验整个任务链、语言和信任；顺序调用识别、翻译、语音合成，释放中间资源。
- `OfflineTaskState` / `OfflineTaskSession`：从声明推导可选择的下一阶段，持有不可变任务快照、取消和结果生命周期。界面只渲染与传递选择。
- `AndroidOfflineProviders` / `DesktopOfflineProviders`：将已安装并通过既有校验的原生模型适配为同一任务接口。Android 复用既有 CT2、GGUF、OCR、Whisper/Vosk、SpeechRuntime 及语音 SDK；Windows 使用已存在的 HearthPipeline 队列和读取器。
- `AndroidSystemVoice` / `AndroidLocalVoice`：Android 现有朗读与文件任务共享引擎初始化、声音选择、原生语音资源与取消机制，输出分别交给播放器或 PCM16 WAV 写入器。

## 正常操作

在 Models → Offline tasks & extensions 刷新已安装引擎，选择原生模型或加载可信插件。选择图片/音频识别或文字翻译后，可组合支持该语言的翻译和语音合成。原始识别文本、翻译结果及最终音频保留在同一次任务中。独立插件协议及所有旧模型包格式不变。

Windows 已注册的外部目录仍需明确授权；Android 独立服务需要符合无 INTERNET 权限与签名身份检查。系统离线声音是可选能力，是否开源取决于已安装的声音提供者。Android 文件识别入口使用有明确采样格式的 PCM16 WAV（16、44.1 或 48 kHz，最长 120 秒）；实时录音继续使用既有流式识别入口。

## 实时能力边界

独立文件任务接口不宣称支持实时音频流或实时摄像头。实时字幕、录音、原生摄像头仍由原有流式控制器管理，但共享翻译路由；Android 朗读已复用公共语音适配器。插件如需进入这些实时入口，应另行声明流式生命周期与背压能力，不以批处理循环冒充流式协议。此次未重写底层原生推理库，未宣称修复之前未经设备确认的兼容性问题。
