package com.budsbattery.bridge

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID
import kotlin.concurrent.thread
import org.json.JSONObject

class MainActivity : Activity() {
    private val sppUuid = UUID.fromString("2e73a4ad-332d-41fc-90e2-16bef06523f2")
    private var socket: android.bluetooth.BluetoothSocket? = null
    private var server: ServerSocket? = null
    @Volatile private var left: Int? = null
    @Volatile private var right: Int? = null
    @Volatile private var caseLevel: Int? = null
    @Volatile private var state = "연결 전"
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var devices: Spinner
    private lateinit var adapter: ArrayAdapter<String>
    private val paired = mutableListOf<BluetoothDevice>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 36, 28, 24) }
        root.addView(TextView(this).apply { text = "Buds Battery Bridge"; textSize = 25f })
        status = TextView(this).apply { text = "버즈를 갤럭시폰에 페어링한 뒤 연결하세요."; textSize = 16f }
        root.addView(status)
        devices = Spinner(this)
        root.addView(devices)
        val refresh = Button(this).apply { text = "페어링된 기기 새로고침"; setOnClickListener { loadDevices() } }
        root.addView(refresh)
        root.addView(Button(this).apply { text = "선택한 버즈 연결"; setOnClickListener { connectSelected() } })
        details = TextView(this).apply { textSize = 20f; setPadding(0, 24, 0, 24) }
        root.addView(details)
        root.addView(TextView(this).apply { text = "아이패드에서 같은 Wi-Fi에 연결한 뒤 아래 주소를 Safari에 입력하세요."; textSize = 14f })
        root.addView(TextView(this).apply { text = "http://${localIp()}:8765"; textSize = 18f })
        root.addView(TextView(this).apply { text = "이 앱이 켜져 있고 버즈에 연결된 동안 배터리 값이 갱신됩니다."; textSize = 13f })
        setContentView(root)
        startHttpServer()
        requestBtPermission()
        loadDevices()
        renderLoop()
    }

    private fun requestBtPermission() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 7)
    }

    private fun btAdapter(): BluetoothAdapter? =
        (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    @Suppress("MissingPermission")
    private fun loadDevices() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestBtPermission(); return
        }
        paired.clear()
        paired.addAll(btAdapter()?.bondedDevices?.sortedBy { it.name ?: it.address } ?: emptyList())
        adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            paired.map { "${it.name ?: "이름 없음"}  ·  ${it.address}" })
        devices.adapter = adapter
        status.text = "페어링 기기 ${paired.size}개 발견"
    }

    @Suppress("MissingPermission")
    private fun connectSelected() {
        val item = paired.getOrNull(devices.selectedItemPosition) ?: run { status.text = "먼저 버즈를 페어링하세요."; return }
        thread {
            try {
                socket?.close()
                state = "연결 중"
                val s = item.createRfcommSocketToServiceRecord(sppUuid)
                socket = s
                s.connect()
                state = "연결됨 · 데이터 대기 중"
                runOnUiThread { status.text = "${item.name} 연결됨. 배터리 데이터 수신 대기 중" }
                val input = s.inputStream
                val output = s.outputStream
                var managerSent = false
                val parser = SppParser { msgId, payload, request, raw ->
                    if (msgId == 97 && payload.size >= 8) {
                        left = payload[2].toInt() and 255
                        right = payload[3].toInt() and 255
                        caseLevel = payload[7].toInt() and 255
                        state = "실시간 수신 중"
                    }
                    if (request) {
                        try { output.write(SppParser.response(raw)); output.flush() } catch (_: Exception) {}
                    }
                    if (!managerSent) {
                        try { output.write(SppParser.request(136, byteArrayOf(1, 1, 34))); output.flush(); managerSent = true } catch (_: Exception) {}
                    }
                }
                val buffer = ByteArray(1024)
                while (!isFinishing && s.isConnected) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    parser.feed(buffer.copyOf(n))
                }
                state = "연결 종료"
            } catch (e: Exception) {
                state = "연결 실패: ${e.message ?: "확인 필요"}"
            }
            runOnUiThread { status.text = state }
        }
    }

    private fun renderLoop() {
        thread {
            while (!isFinishing) {
                runOnUiThread {
                    details.text = "왼쪽: ${left?.let { "$it%" } ?: "--"}\n오른쪽: ${right?.let { "$it%" } ?: "--"}\n케이스: ${caseLevel?.let { "$it%" } ?: "--"}"
                    status.text = state
                }
                Thread.sleep(1000)
            }
        }
    }

    private fun startHttpServer() {
        thread {
            try {
                server = ServerSocket(8765)
                while (!isFinishing) {
                    val client = server!!.accept()
                    thread {
                        try {
                            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                            val request = reader.readLine() ?: ""
                            while (reader.readLine()?.isNotEmpty() == true) {}
                            val body = if (request.startsWith("GET /data")) {
                                JSONObject().put("left", left).put("right", right).put("case", caseLevel).put("state", state).toString()
                            } else HTML
                            val bytes = body.toByteArray()
                            val type = if (request.startsWith("GET /data")) "application/json" else "text/html; charset=utf-8"
                            val headers = "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
                            client.getOutputStream().write(headers.toByteArray()); client.getOutputStream().write(bytes); client.close()
                        } catch (_: Exception) { try { client.close() } catch (_: Exception) {} }
                    }
                }
            } catch (_: Exception) { state = "웹서버 시작 실패" }
        }
    }

    private fun localIp(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val addrs = interfaces.nextElement().inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (!a.isLoopbackAddress && a is Inet4Address) return a.hostAddress ?: "휴대폰-IP"
                }
            }
        } catch (_: Exception) {}
        return "휴대폰-IP"
    }

    override fun onDestroy() {
        try { socket?.close() } catch (_: Exception) {}
        try { server?.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        private val HTML = """<!doctype html><html lang="ko"><meta name="viewport" content="width=device-width,initial-scale=1"><meta charset="utf-8"><title>Buds Battery</title><style>body{font-family:-apple-system,sans-serif;background:#10131a;color:#fff;margin:0;padding:28px}.wrap{max-width:520px;margin:auto}h1{font-size:27px}.grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}.card{background:#202633;border-radius:20px;padding:20px}.wide{grid-column:1/3}.name{color:#aab4c4;font-size:14px}.num{font-size:42px;font-weight:700;margin-top:12px}.state{color:#9da9ba;margin-top:24px}</style><div class="wrap"><h1>Galaxy Buds2 Pro</h1><div class="grid"><div class="card"><div class="name">왼쪽 이어버드</div><div id="l" class="num">--</div></div><div class="card"><div class="name">오른쪽 이어버드</div><div id="r" class="num">--</div></div><div class="card wide"><div class="name">충전 케이스</div><div id="c" class="num">--</div></div></div><div id="s" class="state">갤럭시폰 앱에서 버즈를 연결하세요.</div></div><script>async function tick(){try{let d=await(await fetch('/data')).json();l.textContent=d.left==null?'--':d.left+'%';r.textContent=d.right==null?'--':d.right+'%';c.textContent=d.case==null?'--':d.case+'%';s.textContent=d.state}catch(e){s.textContent='휴대폰 연결을 확인하세요.'}}setInterval(tick,1000);tick()</script></html>"""
    }
}

private class SppParser(val onMessage: (Int, ByteArray, Boolean, ByteArray) -> Unit) {
    private val data = ArrayList<Byte>()
    fun feed(chunk: ByteArray) {
        chunk.forEach { data.add(it) }
        while (data.size >= 7) {
            while (data.isNotEmpty() && (data[0].toInt() and 255) != 0xFD) data.removeAt(0)
            if (data.size < 7) return
            val size = (data[1].toInt() and 255) or ((data[2].toInt() and 255) shl 8)
            val payloadSize = (size and 0x3FF) - 3
            val total = 1 + 2 + (size and 0x3FF) + 1
            if (payloadSize < 0 || total < 7 || total > 2048) { data.removeAt(0); continue }
            if (data.size < total) return
            val raw = ByteArray(total) { data[it] }
            val header = (data[1].toInt() and 255) or ((data[2].toInt() and 255) shl 8)
            val id = data[3].toInt() and 255
            val payload = ByteArray(payloadSize) { data[4 + it] }
            val request = (header and 0x1000) == 0
            onMessage(id, payload, request, raw)
            repeat(total) { data.removeAt(0) }
        }
    }
    companion object {
        fun request(id: Int, payload: ByteArray): ByteArray {
            val size = payload.size + 3
            val out = ByteArray(1 + 2 + size + 1)
            out[0] = 0xFD.toByte()
            out[1] = (size and 255).toByte()
            out[2] = ((size shr 8) and 255).toByte()
            out[3] = id.toByte()
            payload.copyInto(out, 4)
            var crc = 0
            for (b in out.sliceArray(3 until 4 + payload.size)) {
                crc = crc xor ((b.toInt() and 255) shl 8)
                repeat(8) { crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF }
            }
            out[4 + payload.size] = (crc and 255).toByte()
            out[5 + payload.size] = ((crc shr 8) and 255).toByte()
            out[out.lastIndex] = 0xDD.toByte()
            return out
        }
        fun response(raw: ByteArray): ByteArray {
            val out = raw.copyOf()
            val header = (out[1].toInt() and 255) or ((out[2].toInt() and 255) shl 8)
            val responseHeader = header or 0x1000
            out[1] = (responseHeader and 255).toByte()
            out[2] = ((responseHeader shr 8) and 255).toByte()
            return out
        }
    }
}
