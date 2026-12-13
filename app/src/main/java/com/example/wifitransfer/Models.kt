package com.example.wifitransfer

/** 发现到的局域网对端设备 */
data class DiscoveredDevice(
    val name: String,
    val host: String,
    val port: Int,
)

/** 传输方向 */
enum class Direction { SEND, RECEIVE }

/**
 * 当前传输状态。null 表示空闲。
 * 发送与接收共用一个模型，便于 UI 与通知统一渲染。
 */
data class TransferInfo(
    val direction: Direction,
    val peer: String,
    val fileName: String,
    val bytesDone: Long,
    val totalBytes: Long,
)

/** 一次性 UI 事件（Toast / 提示） */
sealed interface UiEvent {
    data class Message(val text: String) : UiEvent
    data class FileReceived(val name: String, val size: Long) : UiEvent
}

/**
 * 日志面板的一行。全部由真实运行事件生成，不含任何装饰性假数据。
 * @param time  HH:mm:ss
 * @param tag   TX / RX / NET / ERR
 * @param text  单行文本
 */
data class LogEntry(
    val time: String,
    val tag: String,
    val text: String,
)

/**
 * 遥测读数。只有真实可测的量才有值，测不到的用 null（UI 显示 "--"）。
 *
 * - [connectMs]  TCP connect 握手耗时，约等于 1.5×RTT（不是纯 RTT，UI 标注为 CONN）
 * - [lossPct]    应用层无法测丢包（TCP 已保证可靠），恒为 null
 * - [chunk]/[chunks]  已发送/总块数，按 64 KiB 分块
 * - [cipher]     当前为明文传输，如实标注为 NONE
 */
data class Telemetry(
    val connectMs: Int? = null,
    val rateBytesPerSec: Long = 0L,
    val chunk: Int = 0,
    val chunks: Int = 0,
    val lossPct: Float? = null,
    val cipher: String = "NONE",
)
