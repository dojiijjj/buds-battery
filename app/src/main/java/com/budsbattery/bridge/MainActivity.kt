package com.budsbattery.bridge

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private var scanning = false
    private var scanner: BluetoothLeScanner? = null
    private val prefs by lazy { getSharedPreferences("airpods_battery", Context.MODE_PRIVATE) }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val payload = result.scanRecord?.getManufacturerSpecificData(0x004C) ?: return
            val battery = AirPodsBatteryDecoder.decode(payload)
            if (battery != null) {
                val leftText = battery.left?.let { "$it%" } ?: "--"
                val rightText = battery.right?.let { "$it%" } ?: "--"
                val caseText = battery.case?.let { "$it%" } ?: "--"
                val state = buildString {
                    append("AirPods Pro 3 연결 신호 확인")
                    if (battery.chargingLeft || battery.chargingRight || battery.chargingCase) append(" · 충전 중")
                }
                prefs.edit()
                    .putString("left", leftText)
                    .putString("right", rightText)
                    .putString("case", caseText)
                    .putString("status", state)
                    .apply()
                runOnUiThread {
                    status.text = "AirPods Pro 3 배터리 수신 완료\n왼쪽: $leftText\n오른쪽: $rightText\n케이스: $caseText\n\n신호 세기: ${result.rssi} dBm"
                    BatteryWidgetProvider.refresh(this@MainActivity)
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            runOnUiThread { status.text = "블루투스 스캔 실패: $errorCode" }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
            setBackgroundColor(0xFF08090B.toInt())
        }
        root.addView(TextView(this).apply {
            text = "AirPods Battery"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
        })
        root.addView(TextView(this).apply {
            text = "AirPods Pro 3 · 배터리 위젯"
            textSize = 14f
            setTextColor(0xFF28D17C.toInt())
            setPadding(0, 8, 0, 24)
        })
        status = TextView(this).apply {
            text = "에어팟의 블루투스 신호를 기다리고 있어요.\n케이스 뚜껑을 열거나 이어버드를 꺼내주세요."
            textSize = 15f
            setTextColor(0xFFE8E8E8.toInt())
            setPadding(0, 0, 0, 24)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "AirPods 배터리 검색 시작"
            setOnClickListener { requestAndScan() }
        })
        root.addView(Button(this).apply {
            text = "검색 중지"
            setOnClickListener { stopScan() }
        })
        root.addView(TextView(this).apply {
            text = "\n위젯 추가: 홈 화면 빈 곳 길게 누르기 → 위젯 → AirPods Battery"
            textSize = 13f
            setTextColor(0xFF9EA4AD.toInt())
        })
        setContentView(root)
    }

    private fun requestAndScan() {
        val needed = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 12) else startScan()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 12 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startScan()
        else status.text = "주변 기기 권한이 필요합니다."
    }

    @Suppress("MissingPermission")
    private fun startScan() {
        if (scanning) return
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            status.text = "휴대폰 블루투스를 켜주세요."
            return
        }
        try {
            scanner = adapter.bluetoothLeScanner
            val activeScanner = scanner ?: run {
                status.text = "BLE 스캐너를 사용할 수 없습니다."
                return
            }
            activeScanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            scanning = true
            status.text = "검색 중… AirPods 케이스를 열거나 이어버드를 꺼내주세요."
        } catch (e: Exception) {
            status.text = "검색 시작 오류: ${e.message}"
        }
    }

    @Suppress("MissingPermission")
    private fun stopScan() {
        try { scanner?.stopScan(callback) } catch (_: Exception) {}
        scanner = null
        scanning = false
        if (::status.isInitialized) status.text = "검색을 중지했어요."
    }

    override fun onDestroy() {
        stopScan()
        super.onDestroy()
    }
}