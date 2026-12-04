# Android workspace style and bidirectional behavior

V16 retains the V15 two-destination interaction model. The physical panels have stable languages and share one direction state: typing, microphone recognition, OCR, or file input on either panel becomes the active source. The other panel receives the result. Face-to-face rotation is presentation only. The language picker offers resources for both directions and does not silently swap the stored panel languages.

Use the original HearthTheme, FeatureBackdrop, HearthCard, AppDesign dimensions, original LanguagePickerContent, FeatureOptionsSheet, ModelSearchField, ModelStatusLabel and existing settings / download controls. Keep compact lists and multi-selection; do not invent parallel themes or new dialog implementations. Camera uses the existing camera screen with its original artwork and toolbar treatment. Queue settings invoke the existing DownloadQueueSettings sheet.

Translation stability: derive catalog edges from the engine's actual declared directions; check runtime eligibility and all required model files; split long text using the existing bounded Unicode-aware TextTranslationChunks path (also for each route leg); preserve the underlying failure in a model/direction-specific message; release the lease even if native cleanup fails. Report native failures in Android logs without logging the input text. No fake successful translation fallback.

Regression evidence: 49 host JUnit tests, catalog smoke against actual compiled engine declarations, and an actual compiled controller/graph smoke with a fixture backend. Android UI and JNI inference remain device acceptance items; no Android device attached. The reported phone error has not been independently reproduced without its diagnostic details.
