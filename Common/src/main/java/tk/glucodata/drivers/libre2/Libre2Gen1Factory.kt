/*      This file is part of Juggluco, an Android app to receive and display         */
/*      glucose values from Freestyle Libre 2(+), Libre 3(+), Dexcom G7/ONE+,        */
/*      Sibionics GS1Sb and GS3, Accu-Chek SmartGuide, CareSens Air and              */
/*      Aidex X sensors.                                                             */
/*                                                                                   */
/*      Copyright (C) 2021 Jaap Korthals Altes <jaapkorthalsaltes@gmail.com>         */
/*                                                                                   */
/*      Juggluco is free software: you can redistribute it and/or modify             */
/*      it under the terms of the GNU General Public License as published            */
/*      by the Free Software Foundation, either version 3 of the License, or         */
/*      (at your option) any later version.                                          */
/*                                                                                   */
/*      Juggluco is distributed in the hope that it will be useful, but              */
/*      WITHOUT ANY WARRANTY; without even the implied warranty of                   */
/*      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.                         */
/*      See the GNU General Public License for more details.                         */
/*                                                                                   */
/*      You should have received a copy of the GNU General Public License            */
/*      along with Juggluco. If not, see <https://www.gnu.org/licenses/>.            */
/*                                                                                   */
/*      Sun Nov 15 13:57:27 CET 2026                                                 */

package tk.glucodata.drivers.libre2

/** Factory lookup runs from the native factory_lookup.hpp, in the same order. */
internal object Libre2Gen1Factory {
    private val runs = intArrayOf(
        0x3d1a99aa, 0x0803, 0x3d1c2580, 0x0803, 0x3d1db538, 0x0803, 0x3d1f48eb, 0x0803,
        0x3d20e0b6, 0x0803, 0x3d227c97, 0x0803, 0x3d241c90, 0x0803, 0x3d25c09f, 0x0803,
        0x3d2768fb, 0x0803, 0x3d291588, 0x0803, 0x3d2ac662, 0x0803, 0x3d2c7b89, 0x0803,
        0x3d2e3517, 0x0803, 0x3d2ff328, 0x0803, 0x3d31b585, 0x0803, 0x3d337c7f, 0x0803,
        0x3d3547fb, 0x0803, 0x3d371815, 0x0803, 0x3d38eccb, 0x0803, 0x3d3ac61f, 0x0803,
        0x3d3ca446, 0x0803, 0x3d3e873f, 0x0803, 0x3d406ef0, 0x0803, 0x3d425b8f, 0x0803,
        0x3d444d37, 0x0803, 0x3d4643b1, 0x0803, 0x3d483f34, 0x0803, 0x3d4a3fda, 0x0803,
        0x3d4c45a3, 0x0803, 0x3d4e5090, 0x0803, 0x3d5060bb, 0x0803, 0x3d52763f, 0x0803,
        0x3d549101, 0x0803, 0x3d56b11c, 0x0803, 0x3d58d6c6, 0x0803, 0x3d5b01e4, 0x0803,
        0x3d5d3290, 0x0803, 0x3d5f68cc, 0x0803, 0x3d61a4b0, 0x0803, 0x3d63e659, 0x0803,
        0x3d662dc7, 0x0803, 0x3d687b14, 0x0803, 0x3d6ace40, 0x0803, 0x3d6d274b, 0x0803,
        0x3d6f866b, 0x0803, 0x3d71eba0, 0x0803, 0x3d7456ea, 0x0803, 0x3d76c864, 0x0803,
        0x3d794028, 0x0803, 0x3d7bbe37, 0x0803, 0x3d7e42c6, 0x0803, 0x3d8066d0, 0x0803,
        0x3d81af8b, 0x0803, 0x3d82fb85, 0x0803, 0x3d844adb, 0x0803, 0x3d859d7e, 0x0803,
        0x3d86f38a, 0x0803, 0x3d884d0b, 0x0803, 0x3d89a9f5, 0x0803, 0x3d8b0a62, 0x0803,
        0x3d8c6e53, 0x0803, 0x3d8dd5d4, 0x0803, 0x3d8f40f3, 0x0803, 0x3d90afa3, 0x0803,
        0x3d92220c, 0x0903, 0x3d93982e, 0x0903, 0x3d9511fb, 0x0903, 0x3d968f9c, 0x0903,
        0x3d981111, 0x0903, 0x3d999659, 0x0903, 0x3d9b1f83, 0x0903, 0x3d9caca9, 0x0903,
        0x3d9e3dbe, 0x0903, 0x3d9fd2ce, 0x0903, 0x3da16bf6, 0x0903, 0x3da30934, 0x0903,
        0x3da4aa97, 0x0903, 0x3da6501e, 0x0903, 0x3da7f9e4, 0x0903, 0x3da9a7ea, 0x0903,
        0x3dab5a3c, 0x0903, 0x3dad10e8, 0x0903, 0x3daecbee, 0x0903, 0x3db08b68, 0x0903,
        0x3db24f66, 0x0903, 0x3db417d8, 0x0903, 0x3db5e4e7, 0x0903, 0x3db7b685, 0x0804,
        0x3db98cdc, 0x0804, 0x3dbb67dd, 0x0804, 0x3dbd4797, 0x0804, 0x3dbf2c30, 0x0804,
        0x3dc1158f, 0x0804, 0x3dc303db, 0x0804, 0x3dc4f715, 0x0804, 0x3dc6ef58, 0x0804,
        0x3dc8ec96, 0x0804, 0x3dcaeef7, 0x0804, 0x3dccf67b, 0x0804, 0x3dcf0330, 0x0804,
        0x3dd11523, 0x0804, 0x3dd32c62, 0x0804, 0x3dd548fa, 0x0804, 0x3dd76b06, 0x0804,
        0x3dd99278, 0x0804, 0x3ddbbf79, 0x0804, 0x3dddf209, 0x0804, 0x3de02a35, 0x0804,
        0x3de2680a, 0x0804, 0x3de4aba4, 0x0804, 0x3de6f50f, 0x0804, 0x3de9444c, 0x0804,
        0x3deb9976, 0x0804, 0x3dedf49a, 0x0804, 0x3df055c6, 0x0804, 0x3df2bd07, 0x0804,
        0x3df52a77, 0x0904, 0x3df79e17, 0x0904, 0x3dfa17f4, 0x0904, 0x3dfc9837, 0x0904,
        0x3dff1edf, 0x0904, 0x3e00d5fd, 0x0904, 0x3e021fcb, 0x0904, 0x3e036ced, 0x0904,
    )

    private val base = FloatArray(1024)
    private val offset = FloatArray(1024)

    init {
        val p0 = -965071f / 1000000f
        val p1 = 10500544f / 10000000f
        val p2 = -1469174f / 1000f
        val p3 = 13193833f / 10000000f
        var first = 1
        for (run in runs.indices step 2) {
            val packed = runs[run + 1]
            val count = packed ushr 8
            val bias = packed and 0xff
            val calibrationBase = (1000f * Float.fromBits(runs[run])) * p1 + p0
            for (index in 0 until count) {
                val intercept = ((bias + index) * 250f) * p3 + p2
                base[first] = calibrationBase
                offset[first] = -intercept / calibrationBase
                first++
            }
        }
    }

    fun writeCoefficients(index: Int, words: ShortArray, start: Int) {
        writeFloat(base[index], words, start)
        writeFloat(offset[index], words, start + 2)
    }

    fun divisorByStorageDays(index: Int, correctionCode: Int): FloatArray {
        val unadjusted = base[index]
        if (index == 0 || correctionCode == 0) return floatArrayOf(unadjusted)
        val scale = correctionCode * 2
        // The correction saturates at 0.1. Slot zero covers all days through 180.
        val last = (3000 + scale - 1) / scale
        return FloatArray(last + 1) { days ->
            val adjustment = minOf((scale * days).toFloat() / 30000f, 0.1f)
            (1f - adjustment) * unadjusted
        }
    }

    fun adjustedDivisor(index: Int, correctionCode: Int, storedDays: Int): Float {
        if (index !in 1..1023) return 0f
        val adjustment = minOf((correctionCode * 2 * maxOf(0, storedDays - 180)).toFloat() / 30000f, 0.1f)
        return (1f - adjustment) * base[index]
    }

    private fun writeFloat(value: Float, words: ShortArray, start: Int) {
        val bits = value.toRawBits()
        words[start] = bits.toShort()
        words[start + 1] = (bits ushr 16).toShort()
    }
}
