#!/usr/bin/env python3
"""Validate actual product call contracts against the compiled source map.
A JVM call and an executed adapter-contract test are different evidence.
Never infer native execution or visual acceptance from the static graph.
"""
import argparse, json, hashlib
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
parser=argparse.ArgumentParser()
parser.add_argument('--android',type=Path,required=True)
parser.add_argument('--desktop',type=Path,required=True)
parser.add_argument('--out',type=Path,required=True)
args=parser.parse_args()
import subprocess,sys
subprocess.run([sys.executable,str(Path(__file__).with_name('sync-workspace.py'))],check=True)

# Each entry names the actual production caller, the owner of its invoked method,
# and the method itself. JVM synthetic default bridges are accepted, not guessed edges.
contracts={
    "雙向文字工作區": {
        "android":[("MainActivity","TypedTranslateScreen","TypedTranslateScreen"),
            ("TypedTranslateScreen","TranslationWorkspacePanel","TranslationWorkspacePanel"),
            ("TypedTranslateScreen","TypedTranslationController","submit"),("TypedTranslationController","AndroidTranslationTasks","resolveTask"),("AndroidTranslationTasks","CapabilityRouter","resolveTranslation"),
            # The controller delegates operation ownership to the shared workspace.
            ("TypedTranslationController","LanguageWorkspace","execute"),
            ("LanguageWorkspace","TranslationTask","execute"),("TranslationTask","TaskService","execute"),
            ("TypedTranslationController","TranslationTaskOwner","translateContent"),
            ("TranslationTaskOwner","EngineLifecycle","use"),
            ("TypedTranslateScreen","WorkspaceInput","swapPanels")],
        "desktop":[("HearthDesktopRoot","TranslationWorkspaceBinding","rememberTranslationWorkspace"),
            ("TranslateScreen","TranslationWorkspacePanel","TranslationWorkspacePanel"),
            ("TranslationWorkspaceBinding","DesktopWorkspaceTasks","translate"),("DesktopWorkspaceTasks","DesktopLanguageResources","translation"),
            ("DesktopWorkspaceTasks","DesktopWorkspaceController","start"),
            ("DesktopWorkspaceController","PipelineContract","start"),
            ("Main","HearthPipeline","<init>"),
            ("HearthPipeline","TaskService","execute"),
            ("HearthPipeline","TaskService","translatePath"),
            ("DesktopEngines","EngineLifecycle","use")],
        "test":"TypedWorkspaceLifecycleTest; DesktopProductArchitectureTest; WorkspaceArchitectureAcceptanceTest"},
    "麥克風辨識回填": {
        "android":[("TypedTranslateScreen","WorkspaceSpeechRoutes","resolve"),
            ("WorkspaceSpeechRoutes","CapabilityRouter","resolve"),
            ("TypedTranslateScreen","MicrophoneInput","recognize"),
            ("MicrophoneInput","SpeechInputSession","prepare"),
            ("MicrophoneInput","TaskService","execute"),("SpeechInputSession","EngineLifecycle","prepare"),
            ("TypedTranslateScreen","WorkspaceTask","acceptInput")],
        "desktop":[("DesktopWorkspaceTasks","DesktopWorkspaceController","start"),
            ("DesktopWorkspaceController","PipelineContract","start"),
            ("HearthPipeline","TaskService","stream"),
            ("DesktopEngines","EngineLifecycle","use"),
            ("TranslationWorkspaceBinding","WorkspaceTask","acceptInput")],
        "test":"WorkspaceArchitectureAcceptanceTest.everyCaptureOriginReturnsToItsOwnPanelAndUsesItsLanguage; DesktopProductArchitectureTest"},
    "語言專屬朗讀":{
        "android":[("TypedTranslateScreen","VoicePlayer","speak"),("VoicePlayer","VoiceSettings","choiceForLanguage"),
            ("VoicePlayer","TaskService","execute"),("VoicePlayer","AndroidLocalVoice","read"),
            ("AndroidLocalVoice","EngineLifecycle","use"),("AndroidLocalVoice","ResourceManager","voiceReady")],
        "desktop":[("DesktopWorkspaceTasks","DesktopWorkspaceController","start"),("HearthPipeline","TaskService","execute"),
            ("HearthPipeline","PipelineContract","synthesize"),("DesktopEngines","EngineLifecycle","use")],
        "test":"OfflineVoicePolicyTest; HearthPipelineTest.finalizedIdentityRunsTranslationAndVoiceExactlyOnce"},
    "面對面／完整對話":{
        "android":[("MainActivity","ConversationScreen","ConversationScreen"),("ConversationScreen","ConversationController","speak"),
            ("ConversationController","WorkspaceSpeechRoutes","resolve"),("ConversationController","TaskService","execute"),
            ("ConversationController","AndroidTranslationTasks","resolveTask"),("ConversationController","MicrophoneInput","capture"),
            ("ConversationController","TranslationTaskOwner","translateContent"),
            ("ConversationVoice","VoicePlayer","speak")],
        "desktop":[("HearthDesktopRoot","TranslationWorkspaceBinding","rememberTranslationWorkspace"),
            ("TranslationWorkspaceBinding","WorkspaceTask","<init>"),("DesktopWorkspaceTasks","DesktopWorkspaceController","start")],
        "test":"ConversationTranscriptTest; DesktopProductArchitectureTest; WorkspaceDirectionTest"},
    "相機／圖片":{
        "android":[("TypedTranslateScreen","CameraTranslateScreen","CameraTranslateScreen"),
            ("CameraTranslateScreen","CameraOcrController","start"),("CameraOcrController","ImageRecognitionSession","recognize"),("ImageRecognitionSession","TaskService","recognizeImage"),
            ("ImageRecognitionSession","EngineLifecycle","use"),("TypedTranslateScreen","WorkspaceTask","acceptInput")],
        "desktop":[("TranslationWorkspaceBinding","DesktopMediaDecoder","capturePhoto"),
            ("TranslationWorkspaceBinding","DesktopOfflineProviders","recognizeFile"),
            ("DesktopOfflineProviders","OfflineTaskService","recognizeFile"),("DesktopOfflineProviders","TaskService","recognizeImage"),
            ("DesktopOfflineProviders","EngineLifecycle","use"),("TranslationWorkspaceBinding","WorkspaceTask","acceptInput")],
        "test":"WorkspaceArchitectureAcceptanceTest.fileRecognitionUsesExplicitProviderAndTaskService; OcrPageTranslationTest"},
    "檔案輸入及組合任務":{
        "android":[# File input is owned by the file-task owner, including the selected provider.
            ("TypedTranslateScreen","WorkspaceFileTaskOwner","begin"),
            ("TypedTranslateScreen","OfflineExtensionsPanel","OfflineExtensionsPanel"),
            ("WorkspaceFileTaskOwner","AndroidOfflineProviders","installed"),
            ("WorkspaceFileTaskOwner","OfflineTaskSession","loadNative"),
            ("WorkspaceFileTaskOwner","OfflineTaskSession","run"),
            ("OfflineTaskSession","OfflineTaskService","run"),
            ("OfflineTaskService","OfflineTaskContract","getInvoke"),
            ("AndroidOfflineProviders","ImageRecognitionSession","recognize"),
            ("AndroidOfflineProviders","TaskService","recognize"),
            ("AndroidOfflineProviders","WorkspaceSpeechRoutes","resolveLocalModel"),
            ("AndroidOfflineProviders","OfflineTaskService","recognizeFile"),
            ("OfflineTaskService","TaskService","execute"),("TypedTranslateScreen","WorkspaceTask","acceptInput")],
        "desktop":[("TranslationWorkspaceBinding","DesktopOfflineProviders","recognizeFile"),
            ("DesktopOfflineProviders","CapabilityRouter","installed"),("DesktopOfflineProviders","OfflineTaskService","recognizeFile"),
            ("OfflineTaskService","TaskService","execute"),("TranslationWorkspaceBinding","WorkspaceTask","acceptInput")],
        "test":"WorkspaceArchitectureAcceptanceTest.fileRecognitionTranslationAndSpeechShareOneTaskAndDisposeIntermediates"},
    "即時字幕":{
        "android":[("CaptionCaptureService","CaptionEngineController","start"),("CaptionEngineController","WorkspaceSpeechRoutes","resolveContinuous"),("WorkspaceSpeechRoutes","CapabilityRouter","resolve"),
            ("CaptionEngineController","CaptionTranslationBridge","offer"),("CaptionTranslationBridge","TaskService","execute"),
            ("CaptionEngineController","SpeechInputSession","release"),("SpeechInputSession","EngineLifecycle","release"),("CaptionTranslationBridge","TranslationTaskOwner","release")],
        "desktop":[("HearthDesktopRoot","CaptionsScreen","CaptionsScreen"),
            ("HearthDesktopRoot","DesktopWorkspaceController","start"),("DesktopWorkspaceController","PipelineContract","start"),
            ("Main","HearthPipeline","<init>"),("HearthPipeline","TaskService","stream"),("HearthPipeline","TaskService","execute")],
        "test":"CaptionTranslationBridgeTest; HearthPipelineTest; DesktopProductArchitectureTest"},
    "螢幕區域翻譯":{
        "android":[("ReadingOverlayService","CameraOcrController","start"),
            ("CameraOcrController","ImageRecognitionSession","recognize"),("ImageRecognitionSession","TaskService","recognizeImage"),("CameraOcrController","TaskService","execute"),
            ("ImageRecognitionSession","EngineLifecycle","use")],
        "desktop":[("HearthDesktopRoot","DesktopScreenReading","start"),("DesktopScreenReading","DesktopReadingController","readFrame"),
            ("DesktopReadingController","TaskService","recognizeImage"),("DesktopReadingController","EngineLifecycle","use"),
            ("DesktopReadingController","PipelineContract","start"),("HearthPipeline","TaskService","execute")],
        "test":"OcrPageTranslationTest; WorkspaceArchitectureAcceptanceTest.screenRegionTranslationKeepsGeometryAndUsesOneEngineOwner"},
    "語言模型能力與路由":{
        "android":[("TranslationModelRegistry","CapabilityRouter","translationModels"),
            ("WorkspaceSpeechRoutes","CapabilityRouter","resolve"),("LanguagePreparation","TranslationLanguageSetup","plan"),
            ("TranslationLanguageSetup","TranslationLanguagePlan","fromInventory")],
        "desktop":[("DesktopModelController","DesktopLanguageResources","<init>"),
            ("DesktopLanguageResources","CapabilityRouter","translationGraph"),
            ("DesktopLanguageResources","TranslationLanguagePlan","fromInventory")],
        "test":"SharedCoreTest.languageDiscoveryDoesNotDependOnWeights; SharedCoreTest.explicitCapabilityChoiceNeverFallsBack; LanguagePlanCostTest"},
    "資源準備／批次下載":{
        "android":[# Preparation and reviewed confirmation precede the same shared enqueue.
            ("CompactResourceLibrary","ResourceManager","prepareModels"),
            ("CompactResourceLibrary","ResourceManager","enqueuePreparedModels"),
            ("ResourceManager","ResourceManager","prepareModels"),
            ("ResourceManager","ResourceManager","checkSpace"),
            ("LanguagePreparation","TranslationLanguagePlan","missing"),("ResourceManager","ResourceCoordinator","plan"),
            ("ResourceManager","ResourceCoordinator","enqueue")],
        "desktop":[("DesktopModelController","DesktopLanguageResources","batch"),
            ("DesktopLanguageResources","ResourceCoordinator","plan"),
            ("DesktopModelController","ResourceCoordinator","enqueue")],
        "test":"ResourceBatchTest; WorkspaceArchitectureAcceptanceTest.uninstalledLanguageIsDiscoverableAndSharedAssetIsAcquiredOnce"},
    "設定與原始主題入口":{
        "android":[("MainActivity","settings_screen","SettingsScreen"),
            ("MainActivity","TypedTranslateScreen","TypedTranslateScreen"),
            ("TypedTranslateScreen","TranslationWorkspacePanel","TranslationWorkspacePanel")],
        "desktop":[("HearthDesktopRoot","TranslationWorkspaceBinding","rememberTranslationWorkspace"),
            ("TranslateScreen","TranslationWorkspacePanel","TranslationWorkspacePanel")],
        "test":"靜態入口已定位；實際畫面與原作者 light/dark 比對需要裝置"},
    "原作者設計元件":{
        "android":[("TranslationWorkspacePanel","FeatureBackdrop","glassPanel"),("TranslationWorkspacePanel","AppDesign","getSpacingSm")],
        "desktop":[("HearthDesktopRoot","HearthTheme","HearthTheme"),("TranslationWorkspacePanel","HearthTheme","getColors"),
            ("TranslationWorkspacePanel","HearthType","getBody")],
        "test":"正式介面確實呼叫原作者元件；像素、主題和實際操作驗收須在裝置上完成"},
    "歷史與診斷":{
        "android":[("CaptionHistoryScreen","CaptionHistoryRepository","list"),("CaptionHistoryScreen","CaptionHistoryRepository","session"),
            ("BenchmarkRunController","BenchmarkWorkerSession","run")],
        "desktop":[("HearthDesktopRoot","DesktopWorkspaceController","exportTranscript"),("HearthDesktopRoot","DesktopWorkspaceController","getSnapshot")],
        "test":"ConversationTranscriptTest；歷史與診斷的來源接口保留"},
    "外部檔案提供者與整合":{
        "android":[# The owner captures the execution identity before starting the session.
            ("OfflineExtensionsPanel","WorkspaceFileTaskOwner","run"),
            ("WorkspaceFileTaskOwner","OfflineTaskSession","run"),("OfflineTaskSession","OfflineTaskService","run"),
            ("OfflineTaskService","TaskService","execute")],
        "desktop":[("DesktopWorkspaceController","DesktopIntegrationServer","start"),
            ("DesktopWorkspaceController","DesktopIntegrationServer","observe"),
            ("DesktopOfflineProviders","OfflineTaskService","recognizeFile")],
        "test":"WorkspaceArchitectureAcceptanceTest.fileRecognitionTranslationAndSpeechShareOneTaskAndDisposeIntermediates"},
}
results={}
missing=[]
for platform,path in [('android',args.android),('desktop',args.desktop)]:
    g=json.loads(path.read_text())
    assert g['target']==platform
    assert not g['violations'] and not g['unlinkedNativeMethods'] and not g['unmappedClasses']
    for f in g['files']:
        assert hashlib.sha256((ROOT/f['path']).read_bytes()).hexdigest()==f['sha256'],f['path']
    index={}
    for row in g['compiledCalls']:
        a,b=map(lambda p:Path(p).stem,row[:2])
        index.setdefault((a,b),[]).append(row)
    if platform=='desktop':
        assert ('TranslationWorkspaceBinding','DesktopWorkspaceController') in index
        assert not any(r[8]=='start' or r[8].startswith('start$') for r in index.get(('TranslationWorkspaceBinding','DesktopWorkspaceController'),[])), 'UI bypasses workspace task admission'
    if platform=='android':
        forbidden=[('TypedTranslateScreen','ConversationController'),('ConversationController','CaptionEngineController'),
            ('CameraOcrController','OcrEngine'),('TypedTranslateScreen','InstalledOfflineTranslator')]
        for a,b in forbidden:
            assert (a,b) not in index, f'Forbidden old ownership: {a} -> {b}'
    for feature,contract in contracts.items():
        matched=[]
        for a,b,method in contract[platform]:
            hits=[r for r in index.get((a,b),[]) if r[8]==method or r[8].startswith(method+'$') or r[8].startswith(method+'-')]
            if not hits:
                missing.append((platform,feature,a,b,method))
            else:
                # retain actual owner, caller, signature, bytecode instruction and source path
                matched.append({'contract':[a,b,method],'call':hits[0],'sites':len(hits)})
        results.setdefault(feature,{})[platform]=matched
if missing:
    for item in missing:print("MISSING",*item)
    raise SystemExit(1)
out=args.out;out.mkdir(parents=True,exist_ok=True)
(out/'product-contract.json').write_text(json.dumps({'contracts':contracts,'evidence':results},ensure_ascii=False,indent=2))
lines=['# 原定產品架構逐項驗證','',
       '每個箭頭均附實際編譯呼叫的位置及來源檔。測試欄是對應的行為測試；原生硬體、權限與實機畫面不以 JVM 證據替代。',
       '', '桌面以 Main 注入 HearthPipeline，功能呼叫 PipelineService 介面；不虛構直接類別呼叫。', '']
for feature,contract in contracts.items():
    lines += ['## '+feature,'','對應行為測試：'+contract['test'],'']
    for platform in ['android','desktop']:
        lines += ['### '+platform,'','| 實際呼叫 | 呼叫來源 | 被呼叫的類別與方法 |','|---|---|---|']
        for entry in results[feature][platform]:
            a,b,method=entry['contract'];r=entry['call']
            lines.append('| '+a+' → '+b+' | `'+r[0]+': '+r[3]+' @'+str(r[5])+'` | `'+r[7]+'.'+r[8]+'` |')
        lines+=['']
(out/'PRODUCT-ACCEPTANCE.md').write_text('\n'.join(lines)+'\n')
print('Verified',len(contracts),'product contracts,',sum(len(x[p]) for x in results.values() for p in ['android','desktop']),'actual call requirements.')
