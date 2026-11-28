# Hearth 离线版使用指南

这个分支保留原 Hearth 的开源许可，新增不依赖固定语言清单的离线模型包，以及独立执行引擎插件。模型权重不嵌入安装包，首次准备时需要取得文件，之后可以断网使用。

## 安装

- Android：选择 FOSS ARM64 APK（非 Play 版），独立插件 APK 另行安装。原生 CT2 翻译要求 64 位 ARM 设备。x86/32 位设备不能使用这个 CT2 运行时。
- Windows：选择 Windows x64 EXE 或 MSI 安装包。未购买商业代码签名证书，因此这是自编译版，不是微软认证的软件发行版。
- GitHub Actions 页面中的 Artifacts 是 ZIP 下载；先解压外层 ZIP，再安装其中的 APK 或 EXE/MSI。构建报告与应用代码均可审查。

## 翻译模型

- `opus-latin-en.zip`：离线拉丁语→英语。模型版本固定、权重经 SHA-256 校验；部分古典短语可能误译。
- SMaLL-100 INT8：多语言双向翻译，包括中文、韩语、法语、英语等。Windows 解压后在 Models 中选择 SMaLL-100 模型目录；Android ARM64 选择 CT2 模型库中的 ZIP 导入。模型不含拉丁语方向。
- 拉丁语与其他语言可通过英语手动中转；当前版本不自动规划多跳翻译。
- 模型由原作者决定实际支持语言。新增 CT2 Marian 或已支持 GGUF 结构的模型，可以按 `docs/local-modules.md` 打包，不修改程序语言清单。

## 语音和图片

Android 原有语音识别支持导入 Whisper 模型；OCR 支持按模型库导入对应的 PaddleOCR ONNX 文件；可安装 F-Droid 的 [eSpeak](https://f-droid.org/packages/com.reecedunn.espeak/) 并在 Android 系统设置选择它作为语音合成引擎。离线扩展工作区也可以使用独立插件提供的文字、音频、图片处理。

Windows：Models → Offline extensions → Register provider folder。将一个可信的模块 ZIP 解压到单独文件夹，选择含 `hearth-plugin.json` 的文件夹。每次执行均需明确授权、核对文件清单和 SHA-256。注册目录会被记住；Forget 仅移除注册，不删除文件。支持独立的 OCR、语音识别和语音合成 CLI 引擎（模板及构建说明见 `docs/offline-extensions.md`）。已知模型的语言和任务能力由其清单声明。

## 新模型与新语言

1. 已有推理适配器兼容的模型：制作数据 ZIP，声明语言、方向和校验值，直接导入。
2. 新架构或新任务：提供独立 Android 插件 APK，或 Windows 可执行插件目录，遵循版本化离线协议。主程序无需为每个新模型发布新版本。
3. 不支持的权重不能仅靠修改语言清单获得推理能力，需要兼容推理引擎。独立插件工作区支持文件和文本任务；实时字幕仍使用 Hearth 内置的流式引擎。
4. Android FOSS 主程序没有 INTERNET 权限；插件不应要求网络权限。Windows 独立可执行插件具有当前用户权限，不是系统级沙箱，只运行可信插件。断网使用不需要任何 API 密钥或云服务。

验收源码：`scripts/acceptance/` 与双平台的 `OfflineAcceptanceTest.kt`。构建成功、模型导入、真实模型推理和实体设备兼容性是不同的测试结论，不能相互替代。
