package com.dcimgallery.raw.data.scan

import java.util.Locale

private val directoryAlbumNames = mapOf(
    "dcim" to "相机照片",
    "camera" to "相机",
    "screenshots" to "截图",
    "screenshot" to "截图",
    "screencaptures" to "截图",
    "screenrecordings" to "录屏",
    "screenrecord" to "录屏",
    "download" to "下载",
    "downloads" to "下载",
    "pictures" to "图片",
    "photos" to "照片",
    "images" to "图片",
    "movies" to "影片",
    "videos" to "视频",
    "documents" to "文档",
    "bluetooth" to "蓝牙接收",
    "weixin" to "微信",
    "wechat" to "微信",
    "comtencentmm" to "微信",
    "weixinwork" to "企业微信",
    "wechatwork" to "企业微信",
    "wework" to "企业微信",
    "comtencentwework" to "企业微信",
    "synologyphotos" to "群晖相册",
    "comsynologyphotos" to "群晖相册",
    "dingtalk" to "钉钉",
    "feishu" to "飞书",
)

internal fun directoryAlbumTitle(name: String): String {
    val displayName = name.trim().ifEmpty { return "存储根目录" }
    val key = displayName.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    return directoryAlbumNames[key] ?: displayName
}
