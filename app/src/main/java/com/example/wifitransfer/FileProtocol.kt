package com.example.wifitransfer

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * 自定义轻量二进制协议（每个连接传输一个文件）：
 *
 * | 字段        | 长度      | 说明                     |
 * |-------------|-----------|--------------------------|
 * | magic       | 4 bytes   | 固定 "WTFR"              |
 * | version     | 1 byte    | 当前为 1                 |
 * | name length | 2 bytes   | 无符号短整型，大端        |
 * | name        | N bytes   | UTF-8 文件名             |
 * | file size   | 8 bytes   | 有符号长整型，大端        |
 * | payload     | size      | 原始文件字节流           |
 *
 * DataInputStream/DataOutputStream 本身不带缓冲区，不会提前读取 payload，
 * 因此头部读取后可以直接按原始流继续读文件内容。
 */
object FileProtocol {
    private val MAGIC = byteArrayOf(0x57, 0x54, 0x46, 0x52) // "WTFR"
    private const val VERSION = 1
    private const val MAX_NAME_BYTES = 4096

    data class Header(val fileName: String, val fileSize: Long)

    fun writeHeader(out: OutputStream, fileName: String, fileSize: Long) {
        val nameBytes = fileName.toByteArray(Charsets.UTF_8)
        require(nameBytes.isNotEmpty() && nameBytes.size <= MAX_NAME_BYTES) {
            "Invalid filename length: ${nameBytes.size}"
        }
        require(fileSize >= 0) { "Invalid file size: $fileSize" }
        DataOutputStream(out).apply {
            write(MAGIC)
            writeByte(VERSION)
            writeShort(nameBytes.size)
            write(nameBytes)
            writeLong(fileSize)
            flush()
        }
    }

    fun readHeader(input: InputStream): Header {
        val dis = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        dis.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "Protocol magic mismatch" }

        val version = dis.readUnsignedByte()
        require(version == VERSION) { "Unsupported protocol version: $version" }

        val nameLen = dis.readUnsignedShort()
        require(nameLen in 1..MAX_NAME_BYTES) { "Invalid filename length: $nameLen" }

        val nameBytes = ByteArray(nameLen)
        dis.readFully(nameBytes)
        val fileName = String(nameBytes, Charsets.UTF_8)

        val fileSize = dis.readLong()
        require(fileSize >= 0) { "Invalid file size: $fileSize" }

        return Header(fileName, fileSize)
    }
}
