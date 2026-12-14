package com.unioncnc.laserguide

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class ActivationActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (SerialSystem.checkStartup(this)) {
            openMain()
            return
        }

        setContentView(R.layout.activity_activation)

        val tvHwid = findViewById<TextView>(R.id.tvHwid)
        val btnCopy = findViewById<Button>(R.id.btnCopyHwid)
        val etSerial = findViewById<EditText>(R.id.etSerial)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val btnActivate = findViewById<Button>(R.id.btnActivate)

        val hwid = SerialSystem.getHwid(this)
        tvHwid.text = hwid

        btnCopy.setOnClickListener {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("HWID", hwid))
            btnCopy.text = "✓ تم النسخ"
            btnCopy.postDelayed({ btnCopy.text = "📋 نسخ" }, 1200)
        }

        btnActivate.setOnClickListener {
            val serial = etSerial.text.toString().trim()
            if (serial.isEmpty()) {
                tvStatus.text = "⚠ أدخل السيريال أولاً"
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.err_red))
                return@setOnClickListener
            }
            if (SerialSystem.verifySerial(this, serial)) {
                SerialSystem.saveSerial(this, serial)
                tvStatus.text = "✓ تم التفعيل بنجاح"
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.ok_green))
                btnActivate.isEnabled = false
                btnActivate.postDelayed({ openMain() }, 700)
            } else {
                tvStatus.text = "✗ السيريال غير صحيح — تأكد إنه مطابق لجهازك"
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.err_red))
            }
        }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
