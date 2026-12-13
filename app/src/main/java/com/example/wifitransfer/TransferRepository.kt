package com.example.wifitransfer

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 全局状态与网络逻辑仓库。
 * 用单例让前台服务（接收/广播）与界面（发现/发送）共享同一份状态，避免 Service 绑定样板代码。
 */
object TransferRepository {

    private const val TAG = "TransferRepo"
    private const val SERVICE_TYPE = "_wifitransfer._tcp"
    private const val BUFFER_SIZE = 64 * 1024
    private const val CONNECT_TIMEOUT = 10_000
    private const val SOCKET_TIMEOUT = 30_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ---------------- 对外暴露的状态 ----------------
    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _transferState = MutableStateFlow<TransferInfo?>(null)
    val transferState: StateFlow<TransferInfo?> = _transferState.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _localDeviceName = MutableStateFlow("")
    val localDeviceName: StateFlow<String> = _localDeviceName.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    /** 日志面板：只保留最近 [LOG_CAPACITY] 行，新的在末尾（UI 从底部插入） */
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    /** 遥测读数：全部来自真实测量，测不到的字段为 null */
    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    // ---------------- 日志 ----------------

    private const val LOG_CAPACITY = 24
    private val timeFmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)

    /**
     * 追加一条真实运行日志。
     * tag: TX 发送 / RX 接收 / NET 发现与注册 / ERR 失败
     */
    @Synchronized
    fun log(tag: String, text: String) {
        val entry = LogEntry(timeFmt.format(java.util.Date()), tag, text)
        val next = (_logs.value + entry).takeLast(LOG_CAPACITY)
        _logs.value = next
    }

    // ---------------- 内部字段 ----------------
    private var appContext: Context? = null
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    // NSD 协商出的实际注册名（可能带系统追加的 "(N)" 冲突后缀），仅内部使用，
    // 绝不能写回 _localDeviceName —— 后者是稳定的 UI 显示名 + 下次注册的期望名。
    private var registeredServiceName: String? = null
    private val resolveListeners = mutableListOf<NsdManager.ResolveListener>()
    private val discovered = LinkedHashMap<String, DiscoveredDevice>()
    private var advertising = false
    private var busy = false

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        nsdManager = appContext!!.getSystemService(Context.NSD_SERVICE) as? NsdManager
        val rawId = try {
            Settings.Secure.getString(appContext!!.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (e: Exception) {
            null
        }
        val suffix = (rawId ?: "0000").takeLast(4).uppercase()
        _localDeviceName.value = "WiFiTransfer-$suffix"
    }

    // ---------------- 设备发现（客户端） ----------------

    fun startDiscovery() {
        val mgr = nsdManager ?: return
        if (_isDiscovering.value) return
        synchronized(discovered) {
            discovered.clear()
            _devices.value = emptyList()
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String?) {
                Log.d(TAG, "discovery started: $serviceType")
                _isDiscovering.value = true
            }

            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Log.w(TAG, "start discovery failed: $errorCode")
                _isDiscovering.value = false
                _events.tryEmit(UiEvent.Message(appContext?.getString(R.string.msg_discovery_failed, errorCode).orEmpty()))
            }

            override fun onDiscoveryStopped(serviceType: String?) {
                Log.d(TAG, "discovery stopped")
                _isDiscovering.value = false
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Log.w(TAG, "stop discovery failed: $errorCode")
                _isDiscovering.value = false
            }

            override fun onServiceFound(info: NsdServiceInfo?) {
                val found = info ?: return
                val resolveListener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                        Log.w(TAG, "resolve failed: $errorCode")
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo?) {
                        if (resolved == null) return
                        val name = resolved.serviceName ?: return
                        // 跳过自己：同时比对协商注册名和稳定名，避免把自己列进设备表
                        if (name == registeredServiceName || name == _localDeviceName.value) return
                        val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            resolved.hostAddresses?.firstOrNull()?.hostAddress
                        } else {
                            @Suppress("DEPRECATION")
                            resolved.host?.hostAddress
                        } ?: return
                        val device = DiscoveredDevice(name, host, resolved.port)
                        synchronized(discovered) {
                            discovered[name] = device
                            _devices.value = discovered.values.toList()
                        }
                        Log.d(TAG, "found device: $device")
                        log("NET", "UNIT ${device.name.substringAfterLast('-')} FOUND")
                    }
                }
                synchronized(resolveListeners) { resolveListeners.add(resolveListener) }
                try {
                    mgr.resolveService(found, resolveListener)
                } catch (e: Exception) {
                    Log.e(TAG, "resolveService error", e)
                }
            }

            override fun onServiceLost(info: NsdServiceInfo?) {
                val name = info?.serviceName ?: return
                synchronized(discovered) {
                    discovered.remove(name)
                    _devices.value = discovered.values.toList()
                }
            }
        }
        discoveryListener = listener
        try {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.e(TAG, "discoverServices error", e)
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        val mgr = nsdManager ?: return
        discoveryListener?.let {
            try {
                mgr.stopServiceDiscovery(it)
            } catch (e: Exception) {
                Log.w(TAG, "stopServiceDiscovery error", e)
            }
        }
        discoveryListener = null
        synchronized(resolveListeners) { resolveListeners.clear() }
        _isDiscovering.value = false
    }

    // ---------------- 服务广播（被发现的接收端） ----------------

    fun startAdvertising(port: Int) {
        val mgr = nsdManager ?: return
        if (advertising) return
        val info = NsdServiceInfo().apply {
            serviceName = _localDeviceName.value
            serviceType = SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo?) {
                // 系统可能因名字冲突把服务名改成 "WiFiTransfer-XXXX (N)"，
                // 只记录到内部字段用于识别自己，不覆盖 UI 稳定显示名。
                registeredServiceName = info?.serviceName
                advertising = true
                Log.d(TAG, "advertising as ${info?.serviceName} (display: ${_localDeviceName.value}) on port $port")
                log("NET", "SERVICE UP :$port")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo?, errorCode: Int) {
                Log.w(TAG, "registration failed: $errorCode")
                _events.tryEmit(UiEvent.Message(appContext?.getString(R.string.msg_register_failed, errorCode).orEmpty()))
            }

            override fun onServiceUnregistered(info: NsdServiceInfo?) {
                advertising = false
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo?, errorCode: Int) {
                Log.w(TAG, "unregistration failed: $errorCode")
            }
        }
        registrationListener = listener
        try {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.e(TAG, "registerService error", e)
        }
    }

    fun stopAdvertising() {
        val mgr = nsdManager ?: return
        registrationListener?.let {
            try {
                mgr.unregisterService(it)
            } catch (e: Exception) {
                Log.w(TAG, "unregisterService error", e)
            }
        }
        registrationListener = null
        registeredServiceName = null
        advertising = false
    }

    // ---------------- 发送文件 ----------------

    fun sendFile(context: Context, device: DiscoveredDevice, uri: Uri) {
        val ctx = context.applicationContext
        if (!tryAcquire()) {
            _events.tryEmit(UiEvent.Message(appContext?.getString(R.string.msg_busy).orEmpty()))
            return
        }
        scope.launch {
            var fileName = "unknown"
            var total = 0L
            try {
                fileName = FileHelper.getDisplayName(ctx, uri)
                total = FileHelper.getFileSize(ctx, uri)
                _transferState.value = TransferInfo(Direction.SEND, device.name, fileName, 0L, total)

                withContext(Dispatchers.IO) {
                    Socket().use { socket ->
                        val t0 = System.nanoTime()
                        socket.connect(InetSocketAddress(device.host, device.port), CONNECT_TIMEOUT)
                        val connectMs = ((System.nanoTime() - t0) / 1_000_000L).toInt()
                        socket.soTimeout = SOCKET_TIMEOUT
                        log("TX", "UPLINK UP ${device.host} ${connectMs}ms")
                        val out = socket.getOutputStream()
                        FileProtocol.writeHeader(out, fileName, total)
                        val chunks = ((total + BUFFER_SIZE - 1) / BUFFER_SIZE).toInt().coerceAtLeast(1)
                        FileHelper.openInputStream(ctx, uri).use { input ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            var done = 0L
                            var read: Int
                            val started = System.nanoTime()
                            var lastChunk = 0
                            while (input.read(buffer).also { read = it } != -1) {
                                out.write(buffer, 0, read)
                                done += read
                                val chunk = ((done + BUFFER_SIZE - 1) / BUFFER_SIZE).toInt()
                                val elapsedSec =
                                    ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.001)
                                val rate = (done / elapsedSec).toLong()
                                if (chunk != lastChunk) {
                                    lastChunk = chunk
                                    log("TX", "CHUNK ${chunk.toString().padStart(2, '0')}/$chunks OK")
                                }
                                withContext(Dispatchers.Main) {
                                    _transferState.value =
                                        TransferInfo(Direction.SEND, device.name, fileName, done, total)
                                    _telemetry.value = Telemetry(
                                        connectMs = connectMs,
                                        rateBytesPerSec = rate,
                                        chunk = chunk,
                                        chunks = chunks,
                                    )
                                }
                            }
                            out.flush()
                        }
                    }
                }
                log("TX", "TX DONE ${FileHelper.formatSize(total)}")
                _events.tryEmit(UiEvent.Message(appContext?.getString(R.string.msg_sent, fileName).orEmpty()))
                _transferState.value = null
                _telemetry.value = Telemetry()
            } catch (e: Exception) {
                Log.e(TAG, "send failed", e)
                log("ERR", "TX FAILED ${e.javaClass.simpleName}")
                _events.tryEmit(UiEvent.Message(appContext?.getString(R.string.msg_send_failed, e.message ?: e.javaClass.simpleName).orEmpty()))
                _transferState.value = null
                _telemetry.value = Telemetry()
            } finally {
                release()
            }
        }
    }

    // ---------------- 接收文件 ----------------

    /** 由前台 Service 在 accept 到连接后调用 */
    fun receiveFile(socket: Socket) {
        if (!tryAcquire()) {
            try { socket.close() } catch (_: Exception) {}
            return
        }
        scope.launch {
            var fileName = "unknown"
            var total = 0L
            var saved: FileHelper.SavedFile? = null
            var success = false
            try {
                withContext(Dispatchers.IO) {
                    socket.soTimeout = SOCKET_TIMEOUT
                    val input = socket.getInputStream()
                    val header = FileProtocol.readHeader(input)
                    fileName = header.fileName
                    total = header.fileSize
                    val peer = socket.inetAddress?.hostAddress ?: "?"
                    log("RX", "DOWNLINK UP $peer")
                    log("RX", "HEADER ${FileHelper.formatSize(total)}")

                    val ctx = appContext ?: throw IllegalStateException("Repository not initialized")
                    val output = FileHelper.createOutputStream(ctx, fileName)
                    saved = output

                    val buffer = ByteArray(BUFFER_SIZE)
                    val chunks = ((total + BUFFER_SIZE - 1) / BUFFER_SIZE).toInt().coerceAtLeast(1)
                    var done = 0L
                    var lastChunk = 0
                    val started = System.nanoTime()
                    while (done < total) {
                        val toRead = minOf(buffer.size.toLong(), total - done).toInt()
                        val read = input.read(buffer, 0, toRead)
                        if (read == -1) break
                        output.out.write(buffer, 0, read)
                        done += read
                        val chunk = ((done + BUFFER_SIZE - 1) / BUFFER_SIZE).toInt()
                        val elapsedSec =
                            ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.001)
                        val rate = (done / elapsedSec).toLong()
                        if (chunk != lastChunk) {
                            lastChunk = chunk
                            log("RX", "CHUNK ${chunk.toString().padStart(2, '0')}/$chunks OK")
                        }
                        withContext(Dispatchers.Main) {
                            _transferState.value =
                                TransferInfo(Direction.RECEIVE, appContext?.getString(R.string.peer_remote).orEmpty(), fileName, done, total)
                            _telemetry.value = Telemetry(
                                rateBytesPerSec = rate,
                                chunk = chunk,
                                chunks = chunks,
                            )
                        }
                    }
                    output.out.flush()
                    output.out.close()
                    FileHelper.finalizeOutput(ctx, output)
                    success = true
                }
                log("RX", "RX DONE ${FileHelper.formatSize(total)}")
                _events.tryEmit(UiEvent.FileReceived(fileName, total))
                _transferState.value = null
                _telemetry.value = Telemetry()
            } catch (e: Exception) {
                Log.e(TAG, "receive failed", e)
                log("ERR", "RX FAILED ${e.javaClass.simpleName}")
                _events.tryEmit(UiEvent.Message(appContext?.getString(R.string.msg_receive_failed, e.message ?: e.javaClass.simpleName).orEmpty()))
                _transferState.value = null
                _telemetry.value = Telemetry()
            } finally {
                if (!success && saved != null) {
                    try {
                        appContext?.contentResolver?.delete(saved!!.uri, null, null)
                    } catch (_: Exception) {
                    }
                }
                try { socket.close() } catch (_: Exception) {}
                release()
            }
        }
    }

    /** 同一时刻只允许一个传输任务，避免进度状态互相覆盖 */
    private fun tryAcquire(): Boolean = synchronized(this) {
        if (busy) false else { busy = true; true }
    }

    private fun release() = synchronized(this) { busy = false }
}
