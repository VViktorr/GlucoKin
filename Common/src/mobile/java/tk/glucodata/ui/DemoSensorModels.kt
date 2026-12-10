package tk.glucodata.ui

import tk.glucodata.BuildConfig
import tk.glucodata.DemoGlucoseSource
import tk.glucodata.SensorTypeName
import tk.glucodata.SensorVendor
import tk.glucodata.ui.components.SensorType
import tk.glucodata.ui.viewmodel.SensorInfo

internal object DemoSensorModels {
    data class Model(
        val family: SensorType,
        val vendor: SensorVendor,
        val type: SensorTypeName,
        val days: Int,
        val id: Int = family.ordinal
    )

    val models = listOf(
        Model(SensorType.LIBRE, SensorVendor.ABBOTT, SensorTypeName.LIBRE_2, 14),
        Model(SensorType.LIBRE, SensorVendor.ABBOTT, SensorTypeName.LIBRE_3, 15, id = 100),
        Model(SensorType.LIBRE, SensorVendor.ABBOTT, SensorTypeName.LINGO, 14, id = 101),
        Model(SensorType.DEXCOM, SensorVendor.DEXCOM, SensorTypeName.DEXCOM_G7, 10),
        Model(SensorType.SIBIONICS, SensorVendor.SIBIONICS, SensorTypeName.SIBIONICS_GS1, 14),
        Model(SensorType.SIBIONICS, SensorVendor.SIBIONICS, SensorTypeName.SIBIONICS_2, 14, id = 102),
        Model(SensorType.SIBIONICS, SensorVendor.SIBIONICS, SensorTypeName.SIBIONICS_GS3, 14, id = 103),
        Model(SensorType.ACCUCHEK, SensorVendor.ROCHE, SensorTypeName.ACCUCHEK_SMARTGUIDE, 14),
        Model(SensorType.CARESENS_AIR, SensorVendor.ISENS, SensorTypeName.CARESENS_AIR, 15),
        Model(SensorType.AIDEX, SensorVendor.MICROTECH, SensorTypeName.AIDEX_LINX, 15),
        Model(SensorType.ICANHEALTH, SensorVendor.SINOCARE, SensorTypeName.ICAN_I3, 15),
        Model(SensorType.MQ, SensorVendor.GLUTEC, SensorTypeName.MQ, 14),
        Model(SensorType.ANYTIME, SensorVendor.YUWELL, SensorTypeName.ANYTIME, 14),
        Model(SensorType.OTTAI, SensorVendor.OTTAI, SensorTypeName.OTTAI_CGM, 14),
        Model(SensorType.MEDTRUM, SensorVendor.MEDTRUM, SensorTypeName.MEDTRUM_EASYSENSE, 14),
    )

    fun describe(sensor: SensorInfo): SensorInfo {
        if (!BuildConfig.SENSOR_DEMO || !sensor.serial.startsWith("DEMO-", ignoreCase = true)) return sensor
        val model = models.firstOrNull { DemoGlucoseSource.serial(it.id).equals(sensor.serial, true) }
            ?: return sensor
        return sensor.copy(
            vendor = model.vendor,
            sensorType = model.type,
            isLibre2Gen1 = model.type == SensorTypeName.LIBRE_2,
            hasLibreHistoryLane = model.type == SensorTypeName.LIBRE_2,
            isSibionics = model.vendor == SensorVendor.SIBIONICS,
            isSibionics2 = model.type == SensorTypeName.SIBIONICS_2,
            isAidex = model.type == SensorTypeName.AIDEX_LINX,
            isMq = model.type == SensorTypeName.MQ,
            isIcan = model.type == SensorTypeName.ICAN_I3,
            isAnytime = model.type == SensorTypeName.ANYTIME,
            isMedtrum = model.type == SensorTypeName.MEDTRUM_EASYSENSE,
            supportsDisplayModes = true
        )
    }
}
