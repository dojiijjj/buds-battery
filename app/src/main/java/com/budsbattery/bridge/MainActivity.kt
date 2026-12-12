package com.budsbattery.bridge

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var output: TextView
    private var scanner: BluetoothLeScanner? = null
    private val rows = LinkedHashMap<String, String>()
    private var scanning = false

    private fun hex(bytes: ByteArray?): String =
        bytes?.joinToString("") { "%02X".format(it) } ?: ""

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            val manufacturer = record.manufacturerSpecificData
            val manufacturerText = StringBuilder()
            var samsung = false

            for (i in 0 until manufacturer.size()) {
                val id = manufacturer.keyAt(i)
                val bytes = manufacturer.valueAt(i)
                if (id == 0x0075) samsung = true
                manufacturerText.append("제조사 ID 0x%04X: %s".format(id, hex(bytes))).append("\n")
            }

            val serviceDataText = StringBuilder()
            record.serviceData?.forEach { (uuid: ParcelUuid, bytes: ByteArray) ->
                serviceDataText.append("서비스 데이터 ${uuid.uuid}: ${hex(bytes)}\n")
            }

            val uuids = record.serviceUuids?.joinToString(", ") { it.uuid.toString() } ?: "없음"
            val name = record.deviceName ?: result.device.name ?: "이름 미공개 기기"
            val raw = hex(record.bytes)
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
            val text = (if (samsung) "★ 삼성 제조사 데이터(0x0075) 감지\n" else "") +
                "[$stamp] $name · RSSI ${result.rssi} dBm\n" +
                "연결 가능: ${if (Build.VERSION.SDK_INT >= 26) result.isConnectable else "확인 불가"}\n" +
                "서비스 UUID: $uuids\n" +
                (if (manufacturerText.isNotEmpty()) manufacturerText.toString() else "제조사 데이터 없음\n") +
                (if (serviceDataText.isNotEmpty()) serviceDataText.toString() else "서비스 데이터 없음\n") +
                "원본 광고 패킷: ${if (raw.isEmpty()) "없음" else raw}"

            synchronized(rows) {
                val key = result.device.address
                rows.remove(key)
                rows[key] = text
                while (rows.size > 25) rows.remove(rows.keys.first())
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
            text = "Buds BLE 패킷 분석기"
            textSize = 25f
        })
        root.addView(TextView(this).apply {
            text = "버즈에 연결하지 않고 BLE 광고만 수신합니다. 아이패드 음악 연결을 유지하세요. 제조사 데이터, 서비스 데이터, UUID, 원본 패킷을 기록합니다."
            textSize = 14f
            setPadding(0, 10, 0, 14)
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
            text = "전체 기록 복사"
            setOnClickListener {
                val snapshot = synchronized(rows) { rows.values.toList().asReversed() }
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Buds BLE packets", snapshot.joinToString("\n\n--------------------\n\n")))
                Toast.makeText(this, "BLE 기록을 복사했어요.", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(Button(this).apply {
            text = "기록 지우기"
            setOnClickListener { synchronized(rows) { rows.clear() }; render() }
        })
        output = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(0, 16, 0, 16)
        }
        val scroll = ScrollView(this)
        scroll.addView(output)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        scanner = manager.adapter?.bluetoothLeScanner
        if (scanner == null) status.text = "블루투스를 켜고 다시 실행하세요."
    }

    private fun hasPermissions(): Boolean =
        if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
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
            status.text = "스캔 중 · 버즈는 아이패드에 연결한 채 가까이 두세요."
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
        output.text = if (snapshot.isEmpty()) "아직 수신된 BLE 광고가 없습니다." else snapshot.joinToString("\n\n====================\n\n")
    }

    override fun onDestroy() {
        stopScan()
        super.onDestroy()
    }
}
