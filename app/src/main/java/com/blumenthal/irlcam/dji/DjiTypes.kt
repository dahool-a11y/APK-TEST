package com.blumenthal.irlcam.dji

enum class SettingsDjiDeviceModel {
    UNKNOWN,
    OSMO_ACTION_2,
    OSMO_ACTION_3,
    OSMO_ACTION_4,
    OSMO_ACTION_5_PRO,
    OSMO_ACTION_6,
    OSMO_POCKET_3,
    OSMO_POCKET_4,
    OSMO_360;

    fun hasImageStabilization(): Boolean = when (this) {
        OSMO_ACTION_4, OSMO_ACTION_5_PRO, OSMO_ACTION_6, OSMO_360 -> true
        else -> false
    }

    fun hasNewProtocol(): Boolean = when (this) {
        OSMO_ACTION_5_PRO, OSMO_ACTION_6, OSMO_POCKET_4, OSMO_360 -> true
        else -> false
    }
}

enum class SettingsDjiDeviceState {
    IDLE, DISCOVERING, CONNECTING, PAIRING, STOPPING_STREAM, PREPARING_STREAM,
    SETTING_UP_WIFI, WIFI_SETUP_FAILED, CONFIGURING, STARTING_STREAM, STREAMING, UNKNOWN
}

enum class SettingsDjiDeviceImageStabilization {
    OFF, ROCK_STEADY, ROCK_STEADY_PLUS, HORIZON_BALANCING, HORIZON_STEADY
}

