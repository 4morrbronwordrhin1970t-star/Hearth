# Hearth 离线版：下载安装

## Android 手机（64 位 ARM）
1. 安装 Hearth-Offline-Android-arm64.apk。这是 FOSS 自编译版，不含 INTERNET 权限。
2. 在 Models / CT2 中导入 opus-latin-en.zip（拉丁语→英语）和 small100-int8.zip（中文、韩语、法语、英语等多语言翻译）。
3. 图片识别在内置 OCR 模型库中安装或导入对应 PaddleOCR 模型。语音识别在 Speech models 中安装 Vosk 或 Whisper；常用英语、中文、法语可以先用轻量 Vosk。韩语可使用支持韩语的多语言 Whisper 模型。
4. 语音合成：安装开源 eSpeak（https://f-droid.org/packages/com.reecedunn.espeak/），**首次打开 eSpeak 完成语音数据初始化**，在 Android 系统文字转语音设置选择 eSpeak。初始化后可断网使用。独立插件 APK 是可选的扩展示例，不是主程序依赖。

## Windows（x64）
1. 安装 Hearth-Offline-Windows-x64.exe 或 .msi，二选一。
2. 在 Models 中导入 opus-latin-en.zip；small100-int8.zip 解压后选择其模型目录。
3. Models → Offline extensions → Register provider folder。分别解压并注册 tesseract.zip（OCR）、espeak-ng.zip（朗读）、whisper.zip（英语 WAV 语音识别）。选择包含 hearth-plugin.json 的文件夹。
4. Windows 内置语音识别也可使用多语言 Whisper 模型；扩展示例的英语 tiny 模型不代表全部可支持语言。无需在线账号或 API 密钥。

## 模型与扩展
- 模型包与主程序独立；CT2 Marian 和已支持的 GGUF 类型可按 docs/local-modules.md 制作新模型包。
- 新推理架构或新功能可通过独立 Android APK / Windows 可执行插件目录接入，见 docs/offline-extensions.md。
- 拉丁语目前提供到英语的模型，可经英语手动中转其他语言。语言支持、质量取决于模型。
- Windows 插件是用户授权执行的本地程序，不是沙箱。仅使用可信插件。
- 开源语音模型、OCR 权重按原作者许可使用；插件内附版本及来源说明。
- Android 主程序使用已成功构建的 ARM64 APK；Windows 使用通过真实模型、OCR、语音识别、语音合成测试的较新版本。Android 模拟器已验证模型导入、插件调用和 OCR；ARM64 原生翻译及真实手机语音使用未完整验证。x86_64 模拟器的 Whisper 初始化异常不代表 ARM64 测试通过。
- SHA256SUMS.txt 用于下载校验。APK 是 QA 自签名版，后续安装包签名变化时可能需要重新安装，先备份应用数据。

详细说明：docs/offline-setup-zh.md、docs/local-modules.md、docs/offline-extensions.md。
