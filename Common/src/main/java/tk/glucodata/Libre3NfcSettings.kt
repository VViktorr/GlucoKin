package tk.glucodata

import android.content.Context

object Libre3NfcSettings {
    const val MODE_AUTOMATIC = 0
    const val MODE_ACTIVATE_A0 = 1
    const val MODE_SWITCH_RECEIVER_A8 = 2

    private const val PREFS_NAME = "tk.glucodata_preferences"
    private const val KEY_MODE = "libre3_nfc_command_mode"
    private fun prefs() = Applic.app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun getMode(): Int = prefs().getInt(KEY_MODE, MODE_AUTOMATIC)

    @JvmStatic
    fun setMode(mode: Int) {
        prefs().edit().putInt(KEY_MODE, sanitizeMode(mode)).apply()
    }

    @JvmStatic
    fun sanitizeMode(mode: Int): Int = when (mode) {
        MODE_ACTIVATE_A0, MODE_SWITCH_RECEIVER_A8 -> mode
        else -> MODE_AUTOMATIC
    }

    @JvmStatic
    fun getCommandByte(nfc1: ByteArray): Byte = when (getMode()) {
        MODE_ACTIVATE_A0 -> 0xA0.toByte()
        MODE_SWITCH_RECEIVER_A8 -> 0xA8.toByte()
        else -> if (nfc1[17] == 1.toByte()) 0xA0.toByte() else 0xA8.toByte()
    }
}
