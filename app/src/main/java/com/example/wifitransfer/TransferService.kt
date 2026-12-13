package com.example.wifitransfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.ServerSocket
import java.net.SocketException

/**
 * 前台服务：常驻监听随机端口、通过 NSD 广播自身、接收文件。
 * 同时根据仓库中的传输状态刷新通知栏进度。
 */
class TransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    /** 仅在传输进行中持有；空闲即释放，避免无谓耗电。 */
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        TransferRepository.init(applicationContext)
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(getString(R.string.app_name), getString(R.string.notif_starting)))
        startServer()
        observeTransferState()
    }

    private fun startServer() {
        try {
            // port = 0 让系统分配空闲端口，避免固定端口冲突
            val socket = ServerSocket(0)
            serverSocket = socket
            val port = socket.localPort
            TransferRepository.startAdvertising(port)
            Log.d(TAG, "listening on port $port")

            acceptThread = Thread {
                while (!Thread.currentThread().isInterrupted) {
                    try {
                        val client = socket.accept()
                        Log.d(TAG, "accepted connection from ${client.inetAddress?.hostAddress}")
                        TransferRepository.receiveFile(client)
                    } catch (e: SocketException) {
                        break
                    } catch (e: Exception) {
                        Log.e(TAG, "accept error", e)
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "startServer failed", e)
            updateNotification(getString(R.string.app_name), getString(R.string.notif_start_failed, e.message.orEmpty()))
        }
    }

    private fun observeTransferState() {
        scope.launch {
            TransferRepository.transferState.collect { info ->
                if (info == null) {
                    releaseWakeLock()
                    updateNotification(getString(R.string.app_name), getString(R.string.notif_waiting))
                } else {
                    // 有实际字节在走，才值得按住 CPU
                    acquireWakeLock()
                    val pct = if (info.totalBytes > 0) {
                        (info.bytesDone * 100f / info.totalBytes).toInt().coerceIn(0, 100)
                    } else 0
                    val title = if (info.direction == Direction.SEND) {
                        getString(R.string.notif_sending, info.fileName)
                    } else {
                        getString(R.string.notif_receiving, info.fileName)
                    }
                    val detail = "${pct}%  ${FileHelper.formatSize(info.bytesDone)}/${FileHelper.formatSize(info.totalBytes)}"
                    updateNotification(title, detail, pct)
                }
            }
        }
    }

    /**
     * 传输中持有 PARTIAL_WAKE_LOCK：前台服务只保证进程存活，不保证 CPU 不睡，
     * 息屏后进 doze 会让 Socket 长时间收不到数据。
     * 关闭引用计数，重复调用不会累加；锁随进程销毁自动释放，这里仍显式回收。
     */
    private fun acquireWakeLock() {
        wakeLock?.let { if (it.isHeld) return }
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire()
        }
        Log.d(TAG, "wake lock acquired")
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        if (lock.isHeld) {
            lock.release()
            Log.d(TAG, "wake lock released")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        acceptThread?.interrupt()
        try { serverSocket?.close() } catch (_: Exception) {}
        releaseWakeLock()
        TransferRepository.stopAdvertising()
        TransferRepository.stopDiscovery()
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.notif_channel_desc) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String, progress: Int? = null): Notification {
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openApp,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_transfer)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .apply {
                if (progress != null) setProgress(100, progress, false)
            }
            .build()
    }

    private fun updateNotification(title: String, text: String, progress: Int? = null) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(title, text, progress))
    }

    companion object {
        private const val TAG = "TransferService"
        private const val CHANNEL_ID = "wifi_transfer_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TAG = "WiFiTransfer:transfer"
    }
}
