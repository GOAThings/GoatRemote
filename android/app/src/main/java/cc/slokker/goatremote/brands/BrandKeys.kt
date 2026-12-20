package cc.slokker.goatremote.brands

import cc.slokker.goatremote.tv.Key

/**
 * The remote's keys in each brand's own names. A key a brand has no name for is null: it is left out (and logged),
 * never sent as something else. The same tables are in RemoteCore (BrandKeys.swift); contracts/brand-keys.json keeps
 * the two the same.
 */
object BrandKeys {
    /** Roku External Control Protocol: POST /keypress/<name>. */
    fun roku(key: Key): String? = when (key) {
        Key.HOME -> "Home"
        Key.BACK -> "Back"
        Key.UP -> "Up"
        Key.DOWN -> "Down"
        Key.LEFT -> "Left"
        Key.RIGHT -> "Right"
        Key.CENTER -> "Select"
        Key.ENTER -> "Enter"
        Key.DELETE -> "Backspace"
        Key.VOLUME_UP -> "VolumeUp"
        Key.VOLUME_DOWN -> "VolumeDown"
        Key.MUTE -> "VolumeMute"
        Key.POWER -> "Power"
        Key.WAKEUP -> "PowerOn"
        Key.MENU, Key.INFO, Key.SETTINGS -> "Info"
        Key.SEARCH -> "Search"
        Key.PLAY_PAUSE -> "Play"
        Key.REWIND, Key.PREVIOUS -> "Rev"
        Key.FAST_FORWARD, Key.NEXT -> "Fwd"
        Key.LAST_CHANNEL -> "InstantReplay"
        Key.CHANNEL_UP -> "ChannelUp"
        Key.CHANNEL_DOWN -> "ChannelDown"
        Key.INPUT -> "InputTuner"
        else -> digit(key)?.let { "Lit_$it" }
    }

    /** Samsung Tizen (ms.remote.control, SendRemoteKey). */
    fun samsung(key: Key): String? = when (key) {
        Key.HOME -> "KEY_HOME"
        Key.BACK -> "KEY_RETURN"
        Key.UP -> "KEY_UP"
        Key.DOWN -> "KEY_DOWN"
        Key.LEFT -> "KEY_LEFT"
        Key.RIGHT -> "KEY_RIGHT"
        Key.CENTER, Key.ENTER -> "KEY_ENTER"
        Key.VOLUME_UP -> "KEY_VOLUP"
        Key.VOLUME_DOWN -> "KEY_VOLDOWN"
        Key.MUTE -> "KEY_MUTE"
        Key.POWER -> "KEY_POWER"
        Key.MENU, Key.SETTINGS -> "KEY_MENU"
        Key.INFO -> "KEY_INFO"
        Key.GUIDE -> "KEY_GUIDE"
        Key.PLAY_PAUSE -> "KEY_PLAY"
        Key.STOP -> "KEY_STOP"
        Key.REWIND, Key.PREVIOUS -> "KEY_REWIND"
        Key.FAST_FORWARD, Key.NEXT -> "KEY_FF"
        Key.CHANNEL_UP -> "KEY_CHUP"
        Key.CHANNEL_DOWN -> "KEY_CHDOWN"
        Key.LAST_CHANNEL -> "KEY_PRECH"
        Key.CAPTIONS -> "KEY_CAPTION"
        Key.INPUT -> "KEY_SOURCE"
        else -> digit(key)?.let { "KEY_$it" }
    }

    /** LG webOS: the pointer input socket's buttons ("type:button\nname:<name>"). */
    fun lg(key: Key): String? = when (key) {
        Key.HOME -> "HOME"
        Key.BACK -> "BACK"
        Key.UP -> "UP"
        Key.DOWN -> "DOWN"
        Key.LEFT -> "LEFT"
        Key.RIGHT -> "RIGHT"
        Key.CENTER, Key.ENTER -> "ENTER"
        Key.VOLUME_UP -> "VOLUMEUP"
        Key.VOLUME_DOWN -> "VOLUMEDOWN"
        Key.MUTE -> "MUTE"
        Key.MENU, Key.SETTINGS -> "MENU"
        Key.INFO -> "INFO"
        Key.GUIDE -> "GUIDE"
        Key.PLAY_PAUSE -> "PLAY"
        Key.STOP -> "STOP"
        Key.REWIND, Key.PREVIOUS -> "REWIND"
        Key.FAST_FORWARD, Key.NEXT -> "FASTFORWARD"
        Key.CHANNEL_UP -> "CHANNELUP"
        Key.CHANNEL_DOWN -> "CHANNELDOWN"
        Key.CAPTIONS -> "CC"
        else -> digit(key)?.toString()
    }

    /** VIZIO SmartCast: "codeset,code" for PUT /key_command/. Play/pause is "play"; the link sends pause every other time. */
    fun vizio(key: Key): String? = when (key) {
        Key.HOME -> "4,15"
        Key.BACK -> "4,0"
        Key.UP -> "3,8"
        Key.DOWN -> "3,0"
        Key.LEFT -> "3,1"
        Key.RIGHT -> "3,7"
        Key.CENTER, Key.ENTER -> "3,2"
        Key.VOLUME_UP -> "5,1"
        Key.VOLUME_DOWN -> "5,0"
        Key.MUTE -> "5,4"
        Key.POWER -> "11,2"
        Key.WAKEUP -> "11,1"
        Key.MENU, Key.SETTINGS -> "4,8"
        Key.INFO -> "4,6"
        Key.PLAY_PAUSE -> "2,3"
        Key.REWIND, Key.PREVIOUS -> "2,1"
        Key.FAST_FORWARD, Key.NEXT -> "2,0"
        Key.CHANNEL_UP -> "8,1"
        Key.CHANNEL_DOWN -> "8,0"
        Key.LAST_CHANNEL -> "8,2"
        Key.CAPTIONS -> "4,4"
        Key.INPUT -> "7,1"
        else -> null
    }

    /** Philips (JointSpace): POST input/key {"key": <name>}. */
    fun philips(key: Key): String? = when (key) {
        Key.HOME -> "Home"
        Key.BACK -> "Back"
        Key.UP -> "CursorUp"
        Key.DOWN -> "CursorDown"
        Key.LEFT -> "CursorLeft"
        Key.RIGHT -> "CursorRight"
        Key.CENTER, Key.ENTER -> "Confirm"
        Key.VOLUME_UP -> "VolumeUp"
        Key.VOLUME_DOWN -> "VolumeDown"
        Key.MUTE -> "Mute"
        Key.POWER -> "Standby"
        Key.MENU -> "Options"
        Key.SETTINGS -> "Adjust"
        Key.INFO -> "Info"
        Key.SEARCH -> "Find"
        Key.PLAY_PAUSE -> "PlayPause"
        Key.STOP -> "Stop"
        Key.REWIND -> "Rewind"
        Key.FAST_FORWARD -> "FastForward"
        Key.PREVIOUS -> "Previous"
        Key.NEXT -> "Next"
        Key.CHANNEL_UP -> "ChannelStepUp"
        Key.CHANNEL_DOWN -> "ChannelStepDown"
        Key.CAPTIONS -> "Subtitle"
        Key.INPUT -> "Source"
        else -> digit(key)?.let { "Digit$it" }
    }

    /** Panasonic VIERA: the X_SendKey event. Play/pause is "play"; the link sends pause every other time. */
    fun panasonic(key: Key): String? = when (key) {
        Key.HOME -> "HOME"
        Key.BACK -> "RETURN"
        Key.UP -> "UP"
        Key.DOWN -> "DOWN"
        Key.LEFT -> "LEFT"
        Key.RIGHT -> "RIGHT"
        Key.CENTER, Key.ENTER -> "ENTER"
        Key.VOLUME_UP -> "VOLUP"
        Key.VOLUME_DOWN -> "VOLDOWN"
        Key.MUTE -> "MUTE"
        Key.POWER -> "POWER"
        Key.MENU, Key.SETTINGS -> "MENU"
        Key.INFO -> "INFO"
        Key.GUIDE -> "EPG"
        Key.PLAY_PAUSE -> "PLAY"
        Key.STOP -> "STOP"
        Key.REWIND -> "REW"
        Key.FAST_FORWARD -> "FF"
        Key.PREVIOUS -> "SKIP_PREV"
        Key.NEXT -> "SKIP_NEXT"
        Key.CHANNEL_UP -> "CH_UP"
        Key.CHANNEL_DOWN -> "CH_DOWN"
        Key.LAST_CHANNEL -> "R_TUNE"
        Key.CAPTIONS -> "STTL"
        Key.INPUT -> "CHG_INPUT"
        else -> digit(key)?.let { "D$it" }
    }?.let { "NRC_$it-ONOFF" }

    /** Xiaomi's own remote service (older Mi TVs and Mi Boxes, port 6095): keyevent&keycode=<name>. */
    fun xiaomi(key: Key): String? = when (key) {
        Key.HOME -> "home"
        Key.BACK -> "back"
        Key.UP -> "up"
        Key.DOWN -> "down"
        Key.LEFT -> "left"
        Key.RIGHT -> "right"
        Key.CENTER, Key.ENTER -> "enter"
        Key.VOLUME_UP -> "volumeup"
        Key.VOLUME_DOWN -> "volumedown"
        Key.POWER -> "power"
        Key.MENU, Key.SETTINGS -> "menu"
        else -> null
    }

    /**
     * Fire TV (the official Fire TV app's API): the action of POST /v1/FireTV?action=<name>; "media:" ones go to
     * /v1/media (play toggles; back/forward start a rewind or fast-forward that play stops).
     */
    fun fireTv(key: Key): String? = when (key) {
        Key.HOME -> "home"
        Key.BACK -> "back"
        Key.UP -> "dpad_up"
        Key.DOWN -> "dpad_down"
        Key.LEFT -> "dpad_left"
        Key.RIGHT -> "dpad_right"
        Key.CENTER, Key.ENTER -> "select"
        Key.VOLUME_UP -> "volume_up"
        Key.VOLUME_DOWN -> "volume_down"
        Key.MUTE -> "mute"
        Key.POWER -> "sleep"
        Key.MENU, Key.SETTINGS -> "menu"
        Key.GUIDE -> "epg"
        Key.PLAY_PAUSE -> "media:play"
        Key.REWIND, Key.PREVIOUS -> "media:back"
        Key.FAST_FORWARD, Key.NEXT -> "media:forward"
        else -> null
    }

    private fun digit(key: Key): Int? = (key.code - Key.NUM0.code).takeIf { it in 0..9 }
}
