package com.unioncnc.laserguide

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object SerialSystem {
    private const val SECRET_KEY = "xK9mP2vL7nQ4wR8tY3uJ6aB1cD5eF0gH_laser_2025_secret"
    private const val PREFS_NAME = "LaserGuideLicense"
    private const val KEY_SERIAL = "serial"

    @SuppressLint("HardwareIds")
    fun getHwid(context: Context): String {
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown"
        val raw = "android:$androidId|model:${Build.MODEL}|board:${Build.BOARD}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun generateSerial(hwid: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(SECRET_KEY.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val hex = mac.doFinal(hwid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
        val s = hex.take(20)
        return s.chunked(4).joinToString("-")
    }

    fun verifySerial(context: Context, serial: String?): Boolean {
        val clean = (serial ?: "").replace("-", "").replace(" ", "").uppercase()
        if (clean.length != 20) return false
        val expected = generateSerial(getHwid(context)).replace("-", "")
        return MessageDigest.isEqual(
            clean.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
    }

    fun saveSerial(context: Context, serial: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SERIAL, serial.trim())
            .apply()
    }

    fun checkStartup(context: Context): Boolean {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SERIAL, null)
        return verifySerial(context, saved)
    }
}
