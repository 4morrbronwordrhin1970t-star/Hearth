# Android navigation and configuration ownership

Phone top-level destinations: Translation (11), Settings (3).
Translation owns source/result panels and contextual input and output actions. Camera capture and recognition use a scoped dialog. Language, speech and voice resource selection use contextual sheets. Screen reading, captions and full conversation are secondary operations, not bottom navigation tabs. File tasks accept an attachment and can return text to Translation. Existing route IDs remain valid for external intents and saved navigation. The TV retains its dedicated interface.

Settings owns the compact resource directory, persistent download queue and application preferences. Model details and import/removal, queue tuning, appearance, shortcuts and diagnostics are secondary destinations. Resource discovery must not activate models or trigger downloads by itself. The language selection persists independently of model availability.

The shared engine and downloader remain responsible for actual model execution and installation. The workspace coordinates release of native resources before capture. Recognition-only input does not append to full conversation history. The original package identity and preference keys remain unchanged.

See ANDROID_WORKSPACE_MODULES.md for implementation responsibilities.
