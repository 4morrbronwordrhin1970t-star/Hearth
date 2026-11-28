# Hearth 全量内置版 · 快速上手

只下载与你设备对应的安装包，不需要另外下载基础模型 ZIP。首次启动自动校验并准备内置资源。建议预留至少 2 GB 空间。原有模型、主题与布局设置保留。

- Android：内置 SMaLL-100 多语言模型、英拉双向模型、Whisper base Q5_1 多语言录音识别及 PaddleOCR 的拉丁、中文/英文/日文、阿拉伯和西里尔文字模型。朗读使用随包提供的 eSpeak Android APK（GPL），在模型管理点「安装内置朗读」，由 Android 系统确认安装；打开 eSpeak 初始化一次并在系统语音设置选择 eSpeak。已有离线系统声音可直接使用。韩语文字翻译已包含；Android 原有 PaddleOCR 尚未提供韩文识别模型。
- Windows：内置同一翻译模型及多语言 Whisper base；图片与语音任务直接提供 Tesseract（拉丁、英语、法语、中文、韩语）及 eSpeak NG，无需注册外部目录。语音设置可选择 eSpeak NG (included)。
- 设置 → 外观 → 使用界面：可在原版与简洁翻译之间切换。
- 更多模型：文字翻译的设置中点「更多语言与模型」（More languages & models），模型库按任务、语言等筛选。Android 保持无 INTERNET 权限，额外模型通过原有浏览器下载与导入入口获取；Windows 使用模型库内的 Download 按钮。高级模型仍需按需下载，不是使用基础翻译的前置条件。

模型许可证：SMaLL-100、OPUS-MT、Whisper.cpp 与 PaddleOCR 对应发布页的模型许可；eSpeak Android 来自 [F-Droid](https://f-droid.org/packages/com.reecedunn.espeak/)（对应源码链接见该页）；Windows Tesseract/eSpeak NG 的 SOURCE.txt、MSYS2-PACKAGES.txt 和许可随引擎一起提供。拉丁语翻译质量受模型限制。Android 仍需要用户授予麦克风、相机和朗读引擎安装许可。
