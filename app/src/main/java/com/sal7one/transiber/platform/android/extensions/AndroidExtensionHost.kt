package com.sal7one.transiber.platform.android.extensions

import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.net.Uri
import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import com.sal7one.hearth.core.modules.OfflineTaskOutput
import kotlinx.coroutines.*
import java.io.File

/** Explicitly selected installed service, no INTERNET-permission providers, no network transport. */
object AndroidExtensionHost {
    data class Provider(val component: ComponentName, val label: String, val version: Long, val signerSha256: Set<String>)
    data class Output(override val text: String, val file: File?, val work: File) : OfflineTaskOutput {
        override val artifact get() = file
        override fun close() { work.deleteRecursively() }
    }
    fun discover(context: Context): List<Provider> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        return pm.queryIntentServices(Intent(Protocol.SERVICE_ACTION), 0).mapNotNull { info ->
            val service = info.serviceInfo ?: return@mapNotNull null
            if (!service.exported || !service.enabled || service.packageName == context.packageName) return@mapNotNull null
            @Suppress("DEPRECATION")
            val pkg = runCatching { pm.getPackageInfo(service.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull() ?: return@mapNotNull null
            if ("android.permission.INTERNET" in pkg.requestedPermissions.orEmpty() ||
                pm.checkPermission("android.permission.INTERNET", service.packageName) == PackageManager.PERMISSION_GRANTED) return@mapNotNull null
            val signers = pkg.signingInfo?.apkContentsSigners.orEmpty().map { sig ->
                java.security.MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.toSet()
            if (signers.isEmpty()) return@mapNotNull null
            Provider(ComponentName(service.packageName, service.name), info.loadLabel(pm).toString(), pkg.longVersionCode, signers)
        }.distinctBy { it.component }.sortedBy { it.label }
    }

    private suspend fun transact(context: Context, provider: Provider, what: Int, request: String? = null,
                                 input: ParcelFileDescriptor? = null, output: ParcelFileDescriptor? = null): String =
        withContext(Dispatchers.Main.immediate) {
            val app = context.applicationContext
            require(discover(app).any { it == provider }) { "Provider is missing or now requests network permission" }
            val response = CompletableDeferred<String>()
            val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
                try {
                    require(msg.what == what) { "Unexpected provider response" }
                    val raw = msg.data.getString("json") ?: error("Provider did not return JSON")
                    require(raw.toByteArray(Charsets.UTF_8).size <= Protocol.MAX_MESSAGE_BYTES) { "Oversized provider response" }
                    response.complete(raw)
                } catch (error: Exception) { response.completeExceptionally(error) }
                true
            })
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    if (response.isCompleted) return
                    try {
                        require(name == provider.component)
                        val message = Message.obtain(null, what)
                        message.replyTo = reply
                        message.data = Bundle().apply {
                            request?.let { putString("json", it) }
                            input?.let { putParcelable("input", it) }
                            output?.let { putParcelable("output", it) }
                        }
                        Messenger(binder).send(message)
                    } catch (error: Exception) { response.completeExceptionally(error) }
                }
                override fun onServiceDisconnected(name: ComponentName) { response.completeExceptionally(IllegalStateException("Provider disconnected")) }
                override fun onBindingDied(name: ComponentName) { response.completeExceptionally(IllegalStateException("Provider binding died")) }
                override fun onNullBinding(name: ComponentName) { response.completeExceptionally(IllegalStateException("Provider refused binding")) }
            }
            val intent = Intent(Protocol.SERVICE_ACTION).setComponent(provider.component)
            val bound = app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            check(bound) { "Cannot bind the selected provider" }
            try { withTimeout(if (what == Protocol.DESCRIBE) 20_000L else Protocol.TIMEOUT_MS) { response.await() } }
            finally { app.unbindService(connection) }
        }

    suspend fun describe(context: Context, provider: Provider): Protocol.Descriptor =
        Protocol.parseDescriptor(transact(context, provider, Protocol.DESCRIBE))

    suspend fun execute(context: Context, provider: Provider, descriptor: Protocol.Descriptor,
                        operation: Protocol.Operation, source: String, target: String, text: String,
                        inputUri: Uri?, inputFile: File? = null): Output = withContext(Dispatchers.IO) {
        require(operation in descriptor.operations)
        require((inputUri != null || inputFile != null) == (operation.input == "file"))
        require(inputUri == null || inputFile == null)
        val request = Protocol.request(operation, source, target, text)
        // Reconfirm the descriptor before each run; an app update may change capabilities.
        require(describe(context, provider) == descriptor) { "Provider capabilities changed; select it again" }
        val owner = currentCoroutineContext()
        val work = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "offline-extension-").toFile()
        try {
            val copy = File(work, "input.bin")
            val output = File(work, operation.outputName)
            require(output != copy)
            if (inputUri != null || inputFile != null) {
                val stream = if (inputUri != null) context.contentResolver.openInputStream(inputUri) else inputFile!!.inputStream()
                requireNotNull(stream) { "Cannot open input file" }
                stream.use { src -> copy.outputStream().use { dst ->
                    var total = 0L; val buffer = ByteArray(65536)
                    while (true) {
                        owner.ensureActive(); val n = src.read(buffer); if (n < 0) break
                        total += n; require(total <= Protocol.MAX_FILE_BYTES) { "Input file exceeds size limit" }
                        dst.write(buffer, 0, n)
                    }
                } }
            }
            val input = if (operation.input == "file") ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY) else null
            val fd = if (operation.output == "file") ParcelFileDescriptor.open(output,
                ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE) else null
            val raw = try { transact(context, provider, Protocol.EXECUTE, request, input, fd) }
            finally { try { input?.close() } finally { fd?.close() } }
            val result = Protocol.parseResult(operation, raw)
            val file = if (result.file) {
                require(output.isFile && output.length() in 1..Protocol.MAX_FILE_BYTES) { "Provider output file is invalid" }
                output
            } else null
            Output(result.text, file, work)
        } catch (error: Throwable) { work.deleteRecursively(); throw error }
    }
}
