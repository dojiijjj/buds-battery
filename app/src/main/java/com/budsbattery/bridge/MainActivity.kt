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
    private var resultCount = 0
    private var appleCount = 0
    private val prefs by lazy { getSharedPreferences("airpods_battery", Context.MODE_PRIVATE) }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            resultCount++
            val record = result.scanRecord
            val applePayload = record?.getManufacturerSpecificData(0x004C)
            if (applePayload != null) {
                appleCount++
                val raw = applePayload.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                val battery = AirPodsBatteryDecoder.decode(applePayload)
                runOnUiThread {
                    status.text = "BLE 신호 수신 중\n주변 신호: ${resultCount}개 · Apple 신호: ${appleCount}개\nApple 데이터: $raw\n신호 세기: ${result.rssi} dBm"
                }
                if (battery != null) {
                    val leftText = battery.left?.let { "$it%" } ?: "--"
                    val caseText = battery.case?.let { "$it%" } ?: "--"
                    val state = if (battery.chargingLeft || battery.chargingCase) "배터리 수신 · 충전 중" else "배터리 수신 완료"
                    prefs.edit()
                        .putString("left", leftText)
                        .putString("case", caseText)
                        .putString("status", state)
                        .apply()
                    runOnUiThread {
                        status.text = "AirPods Pro 3 배터리 데이터 확인!\n왼쪽 유닛: $leftText\n케이스: $caseText\n주변 신호: ${resultCount}개"
                        BatteryWidgetProvider.refresh(this@MainActivity)
                    }
                }
            } else if (resultCount % 10 == 0) {
                runOnUiThread {
                    status.text = "BLE 검색 중…\n주변 신호: ${resultCount}개\nApple 기기 신호: 아직 없음\nAirPods 케이스를 열고 휴대폰 가까이에 두세요."
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            runOnUiThread { status.text = "블루투스 검색 실패: 오류 코드 $errorCode" }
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
            text = "AirPods Pro 3 · 왼쪽 유닛 + 케이스"
            textSize = 14f
            setTextColor(0xFF28D17C.toInt())
            setPadding(0, 8, 0, 24)
        })
        status = TextView(this).apply {
            text = "검색을 누르면 주변 BLE 신호를 확인합니다.\n이 앱은 일반 블루투스 페어링이 아니라 배터리 광고 신호를 수신합니다."
            textSize = 15f
            setTextColor(0xFFE8E8E8.toInt())
            setPadding(0, 0, 0, 24)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "AirPods 신호 검색 시작"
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
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
        } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = needed.distinct().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 12) else startScan()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 12 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startScan()
        else status.text = "주변 기기와 위치 권한을 모두 허용해야 BLE 검색이 가능합니다."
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
            resultCount = 0
            appleCount = 0
            scanner = adapter.bluetoothLeScanner
            val activeScanner = scanner ?: run {
                status.text = "BLE 스캐너를 사용할 수 없습니다."
                return
            }
            activeScanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            scanning = true
            status.text = "주변 BLE 검색 시작… AirPods 케이스를 열고 휴대폰 가까이에 두세요."
        } catch (e: SecurityException) {
            status.text = "권한 오류: ${e.message}"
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