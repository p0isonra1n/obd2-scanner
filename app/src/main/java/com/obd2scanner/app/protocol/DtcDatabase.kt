package com.obd2scanner.app.protocol

/**
 * Offline Diagnostic Trouble Code lookup dictionary covering common generic SAE J2012 codes
 * plus Suzuki-specific ECM, TCM, ABS/ESP, BCM, SRS, and EPS codes (SZ Viewer coverage).
 */
object DtcDatabase {

    private val DESCRIPTIONS: Map<String, String> = mapOf(
        // Generic Powertrain (P0xxx)
        "P0010" to "Camshaft Position Actuator Circuit (Bank 1)",
        "P0011" to "Camshaft Position Timing Over-Advanced (Bank 1)",
        "P0012" to "Camshaft Position Timing Over-Retarded (Bank 1)",
        "P0016" to "Crankshaft / Camshaft Position Correlation (Bank 1 Sensor A)",
        "P0030" to "HO2S Heater Control Circuit (Bank 1 Sensor 1)",
        "P0031" to "HO2S Heater Control Circuit Low (Bank 1 Sensor 1)",
        "P0036" to "HO2S Heater Control Circuit (Bank 1 Sensor 2)",
        "P0100" to "Mass or Volume Air Flow (MAF) Circuit Malfunction",
        "P0101" to "Mass or Volume Air Flow (MAF) Circuit Range/Performance",
        "P0102" to "Mass or Volume Air Flow (MAF) Circuit Low Input",
        "P0103" to "Mass or Volume Air Flow (MAF) Circuit High Input",
        "P0105" to "Manifold Absolute Pressure (MAP) Circuit Malfunction",
        "P0106" to "Manifold Absolute Pressure (MAP) Range/Performance",
        "P0107" to "Manifold Absolute Pressure (MAP) Circuit Low Input",
        "P0108" to "Manifold Absolute Pressure (MAP) Circuit High Input",
        "P0110" to "Intake Air Temperature (IAT) Sensor Circuit",
        "P0112" to "Intake Air Temperature (IAT) Sensor Circuit Low",
        "P0113" to "Intake Air Temperature (IAT) Sensor Circuit High",
        "P0115" to "Engine Coolant Temperature (ECT) Sensor Circuit",
        "P0117" to "Engine Coolant Temperature (ECT) Sensor Circuit Low",
        "P0118" to "Engine Coolant Temperature (ECT) Sensor Circuit High",
        "P0120" to "Throttle Position Sensor (TPS) A Circuit",
        "P0121" to "Throttle Position Sensor (TPS) A Range/Performance",
        "P0122" to "Throttle Position Sensor (TPS) A Circuit Low",
        "P0123" to "Throttle Position Sensor (TPS) A Circuit High",
        "P0128" to "Coolant Thermostat Below Regulating Temperature",
        "P0130" to "O2 Sensor Circuit (Bank 1 Sensor 1)",
        "P0131" to "O2 Sensor Circuit Low Voltage (Bank 1 Sensor 1)",
        "P0132" to "O2 Sensor Circuit High Voltage (Bank 1 Sensor 1)",
        "P0133" to "O2 Sensor Circuit Slow Response (Bank 1 Sensor 1)",
        "P0134" to "O2 Sensor Circuit No Activity Detected (Bank 1 Sensor 1)",
        "P0135" to "O2 Sensor Heater Circuit Malfunction (Bank 1 Sensor 1)",
        "P0136" to "O2 Sensor Circuit (Bank 1 Sensor 2)",
        "P0141" to "O2 Sensor Heater Circuit Malfunction (Bank 1 Sensor 2)",
        "P0171" to "System Too Lean (Bank 1)",
        "P0172" to "System Too Rich (Bank 1)",
        "P0174" to "System Too Lean (Bank 2)",
        "P0175" to "System Too Rich (Bank 2)",
        "P0190" to "Fuel Rail Pressure Sensor Circuit",
        "P0201" to "Injector Circuit Malfunction - Cylinder 1",
        "P0202" to "Injector Circuit Malfunction - Cylinder 2",
        "P0203" to "Injector Circuit Malfunction - Cylinder 3",
        "P0204" to "Injector Circuit Malfunction - Cylinder 4",
        "P0217" to "Engine Coolant Over Temperature Condition",
        "P0220" to "Throttle/Pedal Position Sensor B Circuit",
        "P0234" to "Turbocharger Overboost Condition",
        "P0299" to "Turbocharger Underboost Condition",
        "P0300" to "Random / Multiple Cylinder Misfire Detected",
        "P0301" to "Cylinder 1 Misfire Detected",
        "P0302" to "Cylinder 2 Misfire Detected",
        "P0303" to "Cylinder 3 Misfire Detected",
        "P0304" to "Cylinder 4 Misfire Detected",
        "P0325" to "Knock Sensor 1 Circuit (Bank 1)",
        "P0335" to "Crankshaft Position Sensor A Circuit",
        "P0340" to "Camshaft Position Sensor A Circuit (Bank 1)",
        "P0400" to "Exhaust Gas Recirculation (EGR) Flow Malfunction",
        "P0401" to "EGR Insufficient Flow Detected",
        "P0404" to "EGR Control Circuit Range/Performance",
        "P0420" to "Catalyst System Efficiency Below Threshold (Bank 1)",
        "P0430" to "Catalyst System Efficiency Below Threshold (Bank 2)",
        "P0440" to "Evaporative Emission Control System Malfunction",
        "P0441" to "EVAP System Incorrect Purge Flow",
        "P0442" to "EVAP System Small Leak Detected",
        "P0443" to "EVAP Purge Control Valve Circuit",
        "P0455" to "EVAP System Gross Leak Detected",
        "P0456" to "EVAP System Very Small Leak Detected",
        "P0500" to "Vehicle Speed Sensor (VSS) Malfunction",
        "P0505" to "Idle Air Control System Malfunction",
        "P0506" to "Idle Air Control System RPM Lower Than Expected",
        "P0507" to "Idle Air Control System RPM Higher Than Expected",
        "P0560" to "System Voltage Malfunction",
        "P0562" to "System Voltage Low",
        "P0563" to "System Voltage High",
        "P0601" to "Internal Control Module Memory Checksum Error",
        "P0606" to "ECM / PCM Processor Fault",
        "P0700" to "Transmission Control System (MIL Request)",
        "P0705" to "Transmission Range Sensor Circuit (PRNDL Input)",
        "P0710" to "Transmission Fluid Temperature Sensor Circuit",
        "P0715" to "Input / Turbine Speed Sensor Circuit",
        "P0720" to "Output Speed Sensor Circuit",
        "P0730" to "Incorrect Gear Ratio",
        "P0741" to "Torque Converter Clutch Solenoid Stuck Off",
        "P0750" to "Shift Solenoid A Malfunction",
        "P0841" to "Transmission Fluid Pressure Sensor A Range/Performance",

        // Suzuki-Specific Powertrain (P1xxx)
        "P1450" to "Suzuki: Barometric Pressure Sensor Circuit Range/Performance",
        "P1451" to "Suzuki: Barometric Pressure Sensor Circuit Low/High",
        "P1500" to "Suzuki: Starter Signal Circuit Malfunction",
        "P1510" to "Suzuki: ECM Backup Power Supply Circuit Malfunction",
        "P1530" to "Suzuki: Ignition Timing Adjustment Switch Circuit",
        "P1600" to "Suzuki: Serial Communication Problem (ECM / Immobilizer)",
        "P1610" to "Suzuki: Immobilizer Control System Malfunction",
        "P1614" to "Suzuki: Immobilizer Transponder Key Mismatch",
        "P1621" to "Suzuki: Immobilizer / ECM EEPROM Coding Error",
        "P1642" to "Suzuki: CAN Communication Line Malfunction",
        "P1700" to "Suzuki: CVT / Automatic Transmission Secondary Speed or Pressure Fault",
        "P1705" to "Suzuki: TCM Throttle Position Signal Circuit",
        "P1777" to "Suzuki: CVT Step Motor Circuit Malfunction",

        // Suzuki Chassis / ABS / ESP / EPS (C0xxx / C1xxx)
        "C1015" to "Suzuki ABS: Front-Right Wheel Speed Sensor Circuit / Signal",
        "C1021" to "Suzuki ABS: Front-Left Wheel Speed Sensor Circuit",
        "C1022" to "Suzuki ABS: Front-Left Wheel Speed Sensor Signal Erratic",
        "C1025" to "Suzuki ABS: Front-Right Wheel Speed Sensor Circuit Open/Short",
        "C1028" to "Suzuki ESP: Master Cylinder Pressure Sensor Circuit / Drift",
        "C1031" to "Suzuki ABS: Rear-Left Wheel Speed Sensor Circuit",
        "C1035" to "Suzuki ABS: Rear-Right Wheel Speed Sensor Circuit",
        "C1045" to "Suzuki ABS: Pump Motor / Relay Circuit Malfunction",
        "C1057" to "Suzuki ABS: Battery Power Supply Voltage Abnormal",
        "C1061" to "Suzuki ESP: Steering Angle Sensor Signal / Calibration Fault",
        "C1071" to "Suzuki ESP: Yaw Rate / Lateral G Sensor Fault",
        "C1510" to "Suzuki EPS: Steering Torque Sensor Main/Sub Signal Fault",
        "C1521" to "Suzuki EPS: Power Steering Motor Circuit Fault",
        "C1541" to "Suzuki EPS: Vehicle Speed Signal Missing from ABS/ECM",

        // Suzuki Body / BCM / SRS Airbag (B1xxx)
        "B1013" to "Suzuki SRS: Airbag Control Module Internal Fault",
        "B1021" to "Suzuki SRS: Driver Airbag Squib Circuit Open",
        "B1022" to "Suzuki SRS: Driver Airbag Squib Circuit Short",
        "B1031" to "Suzuki SRS: Passenger Airbag Squib Circuit Open",
        "B1051" to "Suzuki SRS: Driver Seatbelt Pretensioner Circuit Open",
        "B1142" to "Suzuki BCM: Keyless Entry / Smart Key Transponder Low Battery or Signal",
        "B1150" to "Suzuki BCM: Communication Loss with Immobilizer Antenna",
        "B1614" to "Suzuki BCM: Immobilizer / Key Authentication Failure",

        // Network / CAN Bus (U0xxx / U1xxx)
        "U0001" to "High Speed CAN Communication Bus Fault",
        "U0073" to "Control Module Communication Bus A Off",
        "U0100" to "Lost Communication with ECM / PCM",
        "U0101" to "Lost Communication with TCM",
        "U0110" to "Lost Communication with Drive Motor Control Module (DI)",
        "U0111" to "Lost Communication with Battery Energy Control Module (BMS)",
        "U0121" to "Lost Communication with ABS / ESP Control Module",
        "U0131" to "Lost Communication with Power Steering Control Module (EPS)",
        "U0140" to "Lost Communication with Body Control Module (BCM)",
        "U0151" to "Lost Communication with Restraints Control Module (SRS)",
        "U0155" to "Lost Communication with Instrument Panel Cluster (IPC)",
        "U0293" to "Lost Communication with Hybrid/EV Powertrain Control Module",
        "U1100" to "Suzuki CAN: Lost Communication Between ECM and BCM",

        // Tesla / EV High-Voltage Battery, Inverter, Thermal & Charger Codes
        "P0A0D" to "EV/Tesla: High Voltage System Interlock Circuit High (HVIL)",
        "P0A1F" to "EV/Tesla BMS: Battery Energy Control Module Internal Fault",
        "P0A7F" to "EV/Tesla BMS: Hybrid/EV Battery Pack Deterioration (BMS_a066)",
        "P0A80" to "EV/Tesla BMS: High Voltage Battery Pack Imbalance / Replace Pack",
        "P0A94" to "EV/Tesla PCS: DC/DC Converter Performance / LV Support Fault",
        "P0AA6" to "EV/Tesla BMS: High Voltage System Isolation Fault (BMS_f035)",
        "P0C73" to "EV/Tesla Thermal: Motor Electronics Coolant Pump A Control Performance",
        "P0D58" to "EV/Tesla PCS: On-Board Charger AC Input Voltage / Pilot Fault",
        "P1A10" to "Tesla Drive Inverter: Inverter Over-Temperature / Power Limit (DI_a138)",
        "P1A22" to "Tesla Thermal: Heat Pump / Octovalve Actuator Position Fault (VCFRONT_a192)",
        "P1B00" to "Tesla BMS: Cell Brick Voltage Sense Imbalance Warning (BMS_a079)"
    )

    fun lookup(code: String): String {
        val normalized = code.uppercase().trim()
        DESCRIPTIONS[normalized]?.let { return it }

        val system = when (normalized.firstOrNull()) {
            'P' -> "Powertrain"
            'C' -> "Chassis (ABS/ESP/EPS)"
            'B' -> "Body (BCM/SRS/HVAC)"
            'U' -> "Network / CAN Bus"
            else -> "Diagnostic"
        }
        val scope = when (normalized.getOrNull(1)) {
            '0', '2' -> "SAE Generic"
            '1', '3' -> "Manufacturer-Specific"
            else -> "Extended"
        }
        return "$scope $system Fault ($normalized)"
    }
}
