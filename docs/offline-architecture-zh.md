# 离线运行架构

## 模块边界

- `hearth-core/commonMain`：平台无关的任务契约、语言能力、路由图和字幕流水线。它不访问文件系统、不知道 APK 或 EXE，也不直接加载 JNI。
- `hearth-core/jvmSharedMain`：数据模型包格式、独立引擎 IPC 协议、公共任务服务及工作区状态管理。Android 与 Windows 使用相同的请求校验和结果生命周期。
- Android：`InstalledTranslationModels` 从已安装的 CT2 / GGUF 模型构建能力图；`InstalledOfflineTranslator` 只管理当前模型的原生资源。独立引擎使用 Binder 服务；应用安装管理器提供发现能力。
- Windows：`DesktopModelController` 提供已校验模型的不可变任务快照；`HearthPipeline` 执行共享路由；`DesktopEngines` 仅执行一次具体推理。`DesktopExtensionRegistry` 保存已注册目录，`DesktopExtensionHost` 负责进程和文件边界。
- 两端 UI：显示模型能力、参数、进度和结果；选择平台文件或目录。不负责实现推理或决定语言中转路径。

## 翻译

模型声明可用语言方向。每次任务根据已安装模型生成有向图，优先直接翻译，其次选择最少步骤的真实可达路径。图中不写死拉丁语或英语，也不把多个模型的 JSON 塞入单个模型选项。原有模型选项仍只属于单个引擎。任务开始后冻结模型快照；已有用户设置与模型包格式不变。CT2 与兼容 GGUF 模型可共同参与调度。

## 独立任务引擎

`OfflineTaskService` 是独立引擎的统一调用入口：操作 ID、语言、文本或文件、显式信任。平台适配器负责验证提供者身份、文件和运行环境。`OfflineTaskSession` 持有任务状态、取消、错误、输出文件生命周期，两个界面共享实现。Windows 目录注册和执行授权相互独立；仅注册目录不会自动执行。

新增兼容数据模型不需要修改 UI 或路由。新的可执行引擎遵循现有扩展协议，不需要为每种任务添加专用界面代码。

## 本次边界

本次重构覆盖 Android 文字/会话翻译、共享字幕路由、Windows 工作区流水线和两端独立插件工作区。原有流式语音捕获和 Android 的 OCR/语音专用入口仍由原生引擎管理；独立文件任务协议不等同于实时流式接口。没有重写这些已存在的引擎，也没有把尚未实测的设备兼容性标记为通过。既有模型和插件的兼容格式不变。
