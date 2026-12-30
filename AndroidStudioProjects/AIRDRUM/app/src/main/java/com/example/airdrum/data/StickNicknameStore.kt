package com.example.airdrum.data

import android.content.Context

/** 按蓝牙地址持久化鼓槌的本地昵称（App 内显示名） */
class StickNicknameStore(context: Context) {

    private val prefs = context.getSharedPreferences("stick_nicknames", Context.MODE_PRIVATE)

    fun get(address: String): String? =
        prefs.getString(address, null)?.takeIf { it.isNotBlank() }

    fun set(address: String, nickname: String) {
        val trimmed = nickname.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(address).apply()
        } else {
            prefs.edit().putString(address, trimmed).apply()
        }
    }

    fun all(): Map<String, String> =
        prefs.all.mapNotNull { (address, value) ->
            val name = value as? String
            if (name.isNullOrBlank()) null else address to name
        }.toMap()
}
