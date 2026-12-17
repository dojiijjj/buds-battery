package com.budsbattery.bridge

/**
 * Apple BLE proximity-pairing battery decoder.
 * Protocol layout follows the MIT-licensed GreenPods research by Andrew Komkov:
 * https://github.com/andrewkomkov/GreenPods
 * Copyright (c) 2026 Andrew Komkov. See NOTICE for license attribution.
 */
object AirPodsBatteryDecoder {
    private const val AIRPODS_PRO_3_MODEL_ID = 0x2720
    private const val MESSAGE_TYPE = 0x07
    private const val MESSAGE_LENGTH = 27
    private const val UNKNOWN = 0x0F

    data class Battery(val left: Int?, val right: Int?, val case: Int?, val chargingLeft: Boolean, val chargingRight: Boolean, val chargingCase: Boolean)

    fun decode(data: ByteArray): Battery? {
        if (data.size != MESSAGE_LENGTH) return null
        if ((data[0].toInt() and 0xFF) != MESSAGE_TYPE) return null
        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        if (modelId != AIRPODS_PRO_3_MODEL_ID) return null

        val flags = data[5].toInt() and 0xFF
        val primaryIsLeft = flags and 0x20 != 0
        val buds = data[6].toInt() and 0xFF
        val primary = buds ushr 4
        val secondary = buds and 0x0F
        val left = if (primaryIsLeft) primary else secondary
        val right = if (primaryIsLeft) secondary else primary

        val caseByte = data[7].toInt() and 0xFF
        val charging = caseByte ushr 4
        val caseLevel = caseByte and 0x0F

        fun percent(nibble: Int): Int? =
            if (nibble == UNKNOWN) null else nibble.coerceAtMost(10) * 10

        return Battery(
            left = percent(left),
            right = percent(right),
            case = percent(caseLevel),
            chargingLeft = charging and 0x02 != 0,
            chargingRight = charging and 0x01 != 0,
            chargingCase = charging and 0x04 != 0
        )
    }
}
