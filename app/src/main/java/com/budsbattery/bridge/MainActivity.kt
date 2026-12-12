package com.budsbattery.bridge

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var output: TextView
    private var scanner: BluetoothLeScanner? = null
    private val rows = LinkedHashMap<Int, String>()
    private var scanning = false

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            val manufacturer = record.manufacturerSpecificData
            val data = StringBuilder()
            for (i in 0 until manufacturer.size()) {
                val id = manufacturer.keyAt(i)
                val bytes = manufacturer.valueAt(i)
                val hex = bytes.joinToString("") { "%02X".format(it) }
                data.append("제조사 ID 0x%04X: %s".format(id, hex)).append("\n")
            }
            val name = record.deviceName ?: "이름 미공개 기기"
            val isSamsungBuds = (0 until manufacturer.size()).any { manufacturer.keyAt(it) == 0x0075 }
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
            val text = "[$stamp] $name · RSSI ${result.rssi} dBm" +
                if (data.isNotEmpty()) "\n$data" else "\n제조사 데이터 없음"
            synchronized(rows) {
                rows[result.device.hashCode()] = (if (isSamsungBuds) "★ 삼성 제조사 데이터 감지\n" else "") + text
                while (rows.size > 35) rows.remove(rows.keys.first())
            }
            runOnUiThread { render() }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            runOnUiThread { status.text = "스캔 실패: 오류 코드 $errorCode" }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 30, 24, 20)
        }
        root.addView(TextView(this).apply {
            text = "Buds BLE 진단기"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "버즈에 연결하지 않고 주변 BLE 광고 데이터만 수신합니다. 음악 연결을 끊지 않는 방식입니다."
            textSize = 15f
            setPadding(0, 12, 0, 18)
        })
        status = TextView(this).apply { text = "스캔 전"; textSize = 16f }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "BLE 스캔 시작"
            setOnClickListener { ensurePermissionAndScan() }
        })
        root.addView(Button(this).apply {
            text = "스캔 중지"
            setOnClickListener { stopScan() }
        })
        root.addView(Button(this).apply {
            text = "기록 지우기"
            setOnClickListener { synchronized(rows) { rows.clear() }; render() }
        })
        output = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
            setPadding(0, 18, 0, 18)
        }
        val scroll = ScrollView(this)
        scroll.addView(output)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        scanner = manager.adapter?.bluetoothLeScanner
        if (scanner == null) status.text = "블루투스를 켜고 다시 실행하세요."
    }

    private fun hasPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun ensurePermissionAndScan() {
        if (!hasPermissions()) {
            val permissions = if (Build.VERSION.SDK_INT >= 31)
                arrayOf(Manifest.permission.BLUETOOTH_SCAN)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            requestPermissions(permissions, 41)
            return
        }
        startScan()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startScan()
        else status.text = "BLE 스캔 권한이 필요합니다."
    }

    @Suppress("MissingPermission")
    private fun startScan() {
        if (scanning) return
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            status.text = "휴대폰 블루투스를 켜세요."
            return
        }
        scanner = adapter.bluetoothLeScanner
        try {
            scanner?.startScan(null, ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build(), callback)
            scanning = true
            status.text = "스캔 중 · 버즈를 아이패드에 연결한 채 가까이 두세요."
        } catch (e: Exception) {
            status.text = "스캔 시작 실패: ${e.message}"
        }
    }

    @Suppress("MissingPermission")
    private fun stopScan() {
        try { scanner?.stopScan(callback) } catch (_: Exception) {}
        scanning = false
        status.text = "스캔 중지됨"
    }

    private fun render() {
        val snapshot = synchronized(rows) { rows.values.toList().asReversed() }
        output.text = if (snapshot.isEmpty()) "아직 수신된 BLE 광고가 없습니다." else snapshot.joinToString("\n\n--------------------\n\n")
    }

    override fun onDestroy() {
        stopScan()
        super.onDestroy()
    }
}
