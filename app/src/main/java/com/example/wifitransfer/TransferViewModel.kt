package com.example.wifitransfer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 界面对仓库的薄封装，避免 Composable 直接持有 Android Context 做业务逻辑 */
class TransferViewModel : ViewModel() {

    val devices = TransferRepository.devices
    val transferState = TransferRepository.transferState
    val isDiscovering = TransferRepository.isDiscovering
    val localDeviceName = TransferRepository.localDeviceName
    val events = TransferRepository.events
    val logs = TransferRepository.logs
    val telemetry = TransferRepository.telemetry

    private val _downloadLocation = MutableStateFlow("")
    val downloadLocation: StateFlow<String> = _downloadLocation

    /** 从持久化存储刷新显示位置（首次进入 / 选完目录后调用） */
    fun refreshDownloadLocation(context: Context) {
        _downloadLocation.value = FileHelper.currentLocationLabel(context.applicationContext)
    }

    fun setDownloadLocation(context: Context, treeUri: Uri, label: String) {
        FileHelper.setDownloadTree(context.applicationContext, treeUri, label)
        _downloadLocation.value = FileHelper.currentLocationLabel(context.applicationContext)
    }

    fun resetDownloadLocation(context: Context) {
        FileHelper.clearDownloadTree(context.applicationContext)
        _downloadLocation.value = FileHelper.currentLocationLabel(context.applicationContext)
    }

    fun toggleDiscovery() {
        if (isDiscovering.value) TransferRepository.stopDiscovery()
        else TransferRepository.startDiscovery()
    }

    fun send(context: Context, device: DiscoveredDevice, uri: Uri) {
        TransferRepository.sendFile(context, device, uri)
    }
}
