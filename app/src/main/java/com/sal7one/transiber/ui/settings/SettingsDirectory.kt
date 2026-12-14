package com.sal7one.transiber.ui.settings

import java.text.Normalizer
import java.util.Locale

/** Search is a directory only: opening settings must never change the saved engine. */
internal enum class SettingsDirectoryEntry(val keywords: String) {
    BENCHMARK("benchmark benchmarks bench speed latency quality performance gpu cpu compare test models بنشمارك اختبار مقارنة أداء سرعة نماذج 测试 基准 模型 性能"),
    MODEL_LIBRARY("models model library import install remove translation speech voice OCR dictionary IPA pronunciation phonetics spelling grammar syntax morphology language resources understanding Qwen3 UDPipe GGUF HY-MT2 音標 音标 拼音 注音 粵拼 粤拼 辞典 詞典 词典 拼寫 拼写 詞形 词形 語法 语法 句法 理解 語言資源 语言资源 语言包 語言包 匯入 导入 安装 安裝 移除 刪除 删除 نماذج استيراد 模型 導入 模型库"),
    DOWNLOADS("downloads downloader download files storage تنزيل تحميل 下载 下載"),
    BUNDLES("bundles presets setup workflow configuration حزم إعداد إعدادات 配置 预设"),
    SPEECH("stt asr speech recognition transcription language microphone cloud local صوت نسخ التعرف كلام 语音 识别"),
    TRANSLATION("translation translator language arabic english cloud local ترجمة مترجم لغة عربي إنجليزي 翻译 语言"),
    VOICES("tts voice voices read aloud articles male female system cloud local نطق قراءة أصوات صوت 朗读 语音"),
    CAMERA("ocr camera screen reading image text كاميرا صورة شاشة 文本 相机 屏幕"),
    LANGUAGE("app language interface locale language لغة التطبيق واجهة 语言 界面"),
    APPEARANCE("appearance theme dark light home navigation مظهر تنقل سمة داكن فاتح 外观 导航 主题"),
    SHORTCUTS("shortcuts keyboard hotkey launcher اختصارات لوحة مفاتيح 快捷键"),
    OVERLAY("overlay captions languages accessibility controls ترجمة عائمة تراكب تسهيلات 悬浮 字幕"),
    HISTORY("history captions saved recordings export سجل محفوظ تسجيل 历史 记录"),
    HELP("help diagnostics errors support مساعدة أخطاء تشخيص 帮助 错误"),
}

/** Benchmarks stay available in basic mode. TVs never advertise local model work. */
internal fun settingsDirectoryEntries(
    cloudAvailable: Boolean,
    localModelsAllowed: Boolean,
    advanced: Boolean,
): List<SettingsDirectoryEntry> = buildList {
    if (localModelsAllowed) {
        add(SettingsDirectoryEntry.BENCHMARK)
        add(SettingsDirectoryEntry.MODEL_LIBRARY)
        add(SettingsDirectoryEntry.DOWNLOADS)
    }
    if (localModelsAllowed || cloudAvailable) add(SettingsDirectoryEntry.BUNDLES)
    SettingsFeature.entries.forEach { feature ->
        if (localModelsAllowed && !cloudAvailable) return@forEach
        if (settingsStageLocations(feature, cloudAvailable, localModelsAllowed).isNotEmpty()) {
            add(when (feature) {
                SettingsFeature.SPEECH -> SettingsDirectoryEntry.SPEECH
                SettingsFeature.TRANSLATION -> SettingsDirectoryEntry.TRANSLATION
                SettingsFeature.VOICES -> SettingsDirectoryEntry.VOICES
                SettingsFeature.CAMERA -> SettingsDirectoryEntry.CAMERA
            })
        }
    }
    add(SettingsDirectoryEntry.LANGUAGE)
    add(SettingsDirectoryEntry.APPEARANCE)
    add(SettingsDirectoryEntry.SHORTCUTS)
    add(SettingsDirectoryEntry.OVERLAY)
    add(SettingsDirectoryEntry.HISTORY)
    add(SettingsDirectoryEntry.HELP)
}

/** Match all words against localized labels and common terms, ignoring accents/Arabic marks. */
internal fun settingsSearchMatches(
    entry: SettingsDirectoryEntry,
    query: String,
    title: String,
    detail: String,
): Boolean {
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .replace("ـ", "")
        .lowercase(Locale.ROOT)
    val words = normalize(query).trim().split(Regex("\\s+")).filter(String::isNotBlank)
    val haystack = normalize("$title $detail ${entry.keywords}")
    return words.all(haystack::contains)
}
