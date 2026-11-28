# Offline executable extension protocol v1

Hearth has two separate mechanisms.

- **Data-only model packs**: supported native CT2 and GGUF adapters. ZIP import in Models. No code runs from an imported model package.
- **Independent executable providers**: model architecture, language and task type are not hard-coded into the app. A provider implements its own runtime and operations and can be installed without rebuilding Hearth. In Models, choose **Offline tasks & extensions**. Native installed engines and trusted independent providers share the batch task service. Compatible image/audio recognition, translation and speech synthesis can be composed into one task. Authorized providers declaring concrete language pairs also participate in automatic translation routing. Custom file/text operations remain available. This batch interface does not imply streaming microphone or camera support.

## Contract

A provider returns UTF-8 JSON with `schemaVersion: 1`, an ID and label and 1–64 operations. See `examples/offline-extension/descriptor.json`. Each operation declares a stable ID, human label, free-form task kind, input/output (`text` or `file`), MIME types, a safe output filename, and source/target language arrays. Empty arrays permit a user-entered language tag. Codes may include BCP-47 private-use tags. The provider must validate real model support; declaring a language does not make the model capable of translating it.

Request: `{"schemaVersion":1,"operation":"id","source":"la","target":"en","text":"..."}`. File inputs are separate; the text field is empty for file inputs.

Success: `{"schemaVersion":1,"ok":true,"text":"...","file":false}` (file true only when an actual output file is written). Failure: `{"schemaVersion":1,"ok":false,"error":"..."}`.

Limits: 64 KiB text, 64 KiB descriptor, 256 KiB JSON message, 512 MiB user-selected input/output file, 10-minute host deadline. File results are saved only on explicit user request. A provider must close its output before replying. A provider never receives an arbitrary host destination path on Android.

## Windows

Choose an unpacked trusted provider folder. The desktop remembers registered provider paths; Forget removes only the registration, not model or provider files. Each session requires explicit trust; every execution verifies all pins. A `hearth-plugin.json` contains the descriptor, an explicit .exe entrypoint and SHA-256/size pins for the entire folder. Run:

```sh
python3 scripts/pin-offline-extension.py ./provider ./descriptor.json --entrypoint hearth-cli-adapter.exe
```

The host verifies the inventory and all hashes immediately before executing, invokes the executable without a shell, and gives it:

```
--request <request.json> --response <response.json> --input <read-only copy or empty> --output <output path or empty>
```

The work directory is private to the run. An executable provider has the same permissions as the user; this is not an OS sandbox. Inspect and trust the publisher before running it. Physically disable networking for guaranteed disconnection. No provider executes automatically on discovery, installation or selection.

The .NET 8 sample `examples/offline-extension/windows` is also a generic CLI adapter. Compile it using `dotnet publish -r win-x64 --self-contained true -c Release`. Put the resulting executable and your compatible command-line engine in a folder. Copy a `cli-profile.json` and adapt its arguments, then pin the folder. Profiles for eSpeak NG, Tesseract and whisper.cpp are supplied as templates. Each operation chooses one pinned executable, a list of arguments, and a result mode (`stdout`, `textfile`, or `file`). The adapter substitutes `{input}`, `{output}`, `{root}`, `{source}`, `{target}`, `{sourceMapped}`, `{targetMapped}`, and `{textFile}` as literal arguments, not shell text. User text is never interpolated into command-line arguments; it is provided through the UTF-8 text file or explicitly enabled stdin. The engine and model weights remain separate resources. Additional CLI-compatible engines can be added without editing the host or wrapper.

## Android

Install a separate trusted extension APK. Its exported service advertises action `com.sal7one.hearth.OFFLINE_EXTENSION_V1`. Hearth only lists services in packages that do not request or hold INTERNET permission. When the user chooses a provider, Hearth binds to its explicit component, verifies package version/signing identity, and exchanges Android Messenger messages. The service receives `what=1` (describe) or `what=2` (execute), with the request JSON under Bundle key `json`, and optional read-only `ParcelFileDescriptor` under `input` and write-only `output`. Reply to `Message.replyTo` with matching what and JSON under `json`. The provider runs in its own APK process with its own model resources. The provider may load models from its own app storage or a user-granted document tree; it never needs the host to know that format. The sample service contains a deliberately small glossary and file operations, plus an adapter for installed non-network Android TTS voices. The sample does not claim full Latin translation or that all device voices are open-source. If desired use an independently installed open-source offline voice engine.

Build the example using the root Gradle wrapper:

```sh
./gradlew -p examples/offline-extension/android assembleDebug
```

## Acceptance and limits

Host-side smoke test compiles the actual shared protocol and desktop host, starts a real fixture executable in a network-isolated Linux namespace and exercises declared language, custom task kind, file/text I/O, and rejection of unpinned or tampered executable files. The Windows .NET and Android service examples require their respective CI/device tests. Live pipelines remain implemented by the original streaming engines. The shared batch pipeline can combine compatible native and independent providers. The generic workspace supports independently provided executable implementations; it cannot turn an arbitrary weight file into an executable model without a compatible engine. No passwords, credentials or private files are included.
