# Language workspace architecture

## Product boundary

Hearth has one content-centered workspace. Typed, captured, recognized and imported
text all enter as LanguageContent; translation, lookup, analysis, explanation and
reading are operations on that content. A word, phrase, sentence or document is
a presentation and execution-policy distinction, not a separate product or pipeline.
Automatic lookup is inexpensive and optional; translation never requires an
analysis or an instruction model. Explicit analysis and explanation preserve
existing translation.

## Ownership and dependency direction

    Android / desktop presentation
      -> existing workspace controller (user intent, capture/playback, persistence)
      -> LanguageWorkspace (shared content identity, operation admission,
                            independent result/status slots, stale-result rejection)
      -> TaskService / LanguageUnderstandingTask / DocumentTranslation
      -> existing CapabilityRouter + ResourceInventory
      -> platform adapters / EngineLifecycle / existing workload admission
      -> native engines and data

LanguageWorkspace is the shared content-task state owner, not a second model
registry, a resource downloader, or an engine scheduler. WorkspaceInput and
WorkspaceDirection still describe the editing panels; WorkspaceTask still binds
capture/voice provenance to the physical panel and edit revision. A content task
ticket binds a specific subject and operation attempt to the shared result state.
Platform controllers own physical jobs and release resources before starting an
incompatible workload. ResourceManager (Android) and the desktop resource
adapter expose descriptors and verified inventory, not user flows.

UI sends intents and observes results. It must not open lexicons, resolve an
inference route, call a native analysis function, or combine inference stages.
Presentation state (expanded rows, dialogs, history/draft persistence) does not
own task results. Capture and voice retain their existing platform owners.

## Content operations

The operation kinds are existing WorkspaceTaskKind values plus lookup, analysis
and understanding. Each has its own status and typed result. A new original or
target invalidates all content results; repeating a single operation supersedes
only its previous attempt. An old completion or failure cannot mutate a newer
subject or attempt. A completed translation survives analysis/explanation and
their failures. Explicit explanation consumes available evidence; it does not
implicitly run syntax/translation or force an absent resource to be installed.

The common execution entry uses existing task functions. Translation uses the
existing selected translation adapter and document policy. Lookup/analysis use
dictionary/morphology/syntax adapters. Explanation uses an understanding adapter
and already available evidence. Model identity and data readiness stay in the
existing capability and resource contracts. Resource absence/failure is a stage
outcome, never fabricated output.

## Integration order and acceptance

1. Establish the shared state and operation entry, including subject/attempt
   invalidation, independent results and cancellation tests.
2. Move Android workspace business execution out of Compose into its existing
   controller and platform adapter. Preserve capture, voice, history and draft
   behavior; no new navigation.
3. Bind desktop to the same state/operation entry and connect its existing
   platform adapters. Missing implementations are explicit gaps at this boundary,
   not reasons to create another desktop workflow.
4. Fill platform adapter gaps, complete resource lifecycle and real native
   builds, and verify end-to-end flows. No model or engine dictates product
   structure.

Architecture acceptance: both platforms route all content operations through
the common state/task boundary; changing text/languages rejects all stale work;
retrying or cancelling one operation cannot clear other completed results;
optional analyses do not block translation; UI imports no execution adapter;
existing capture/voice/streaming tasks keep their established contracts.

## Integration checkpoint

The shared task subject is a snapshot of the editor draft; panel editing and
draft persistence remain platform bindings, never a second owner of computed
results. Android submits translation and enrichment to LanguageWorkspace.execute.
Its older translation state is a compatibility projection; the screen reads
the shared operation results and statuses. Resource updates are observed by the
controller; the presentation only displays the shared resource projection.

Desktop retains its existing PipelineService/TaskService transport, launched
inside the common translation execution boundary. Enrichment uses that same
LanguageWorkspace operation entry with platform ports. The inventory projects
ready, needs-resources and unavailable states without creating another catalog.
A deferred intent is cancelled on edit or explicit cancellation. Failed
sub-stages retain diagnostics: a task with no successfully completed sub-stage
is FAILED, while a genuine empty lookup is COMPLETE.

The desktop and Android lexical data adapters now share one database schema,
catalog and lookup implementation. The desktop UDPipe runtime uses the pinned
Android JNI sources and the common CoNLL-U parser, verified against all ten
actual models via the desktop workspace controller. Desktop installation uses
the existing model library, with explicit per-pin license acceptance.

Qwen understanding is a separate capability, sharing the GGUF lifecycle rather
than becoming a translation provider. The common pin, JSON output contract,
desktop adapter and JNI object have been compiled; actual Qwen weights and the
fully linked updated llama runtime are still required for inference acceptance.
Document translation uses the same paragraph-preserving policy, context envelope,
native-token-limit retry and direct-HY-MT2 preference contract across platforms.
The actual desktop controller/pipeline is tested with a deterministic fixture;
real HY-MT2 inference and Windows/macOS packaging remain unverified.
These are implementation checkpoints, not completion of the delivery gates.
