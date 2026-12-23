package cc.slokker.goatremote

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cc.slokker.goatremote.data.PrefKeys

/** As opções (Mais → Opções), guardadas nas SharedPreferences "options" com os nomes de sempre. */
class Options(private val prefs: SharedPreferences) {
    var haptics by mutableStateOf(prefs.getBoolean(PrefKeys.HAPTICS, true))
        private set
    /** Os botões de volume do telemóvel mexem no volume da TV (com a app aberta). */
    var volumeButtons by mutableStateOf(prefs.getBoolean(PrefKeys.VOLUME_BUTTONS, true))
        private set
    /** The Numbers layout in the layout switch. Off by default; on for whoever was already using it. */
    var numberKeys by mutableStateOf(
        if (prefs.contains(PrefKeys.NUMBER_KEYS)) prefs.getBoolean(PrefKeys.NUMBER_KEYS, false)
        else prefs.getString(PrefKeys.LAYOUT, null) == RemoteLayout.NUMBERS.name,
    )
        private set
    /** The names under the keys at the bottom of the remote (Options → Key names): on by default. */
    var keyNames by mutableStateOf(prefs.getBoolean(PrefKeys.KEY_NAMES, true))
        private set
    /** On a tablet on its side, the arrows on the right and the panel on the left (Settings → Switch sides). */
    var switchSides by mutableStateOf(prefs.getBoolean(PrefKeys.SWITCH_SIDES, false))
        private set
    /** Dark, white, or following the phone (the default). */
    var theme by mutableStateOf(ThemeChoice.saved(prefs.getString(PrefKeys.THEME, null)))
        private set
    /** Superfície de toque ou setas (D-pad). Quem tinha as "setas nas bordas" ligadas começa nas setas. */
    var layout by mutableStateOf(
        RemoteLayout.saved(prefs.getString(PrefKeys.LAYOUT, null), prefs.getBoolean(PrefKeys.DPAD_TAPS, false)),
    )
        private set

    fun changeHaptics(on: Boolean) { haptics = on; prefs.edit().putBoolean(PrefKeys.HAPTICS, on).apply() }
    fun changeVolumeButtons(on: Boolean) { volumeButtons = on; prefs.edit().putBoolean(PrefKeys.VOLUME_BUTTONS, on).apply() }
    fun changeNumberKeys(on: Boolean) { numberKeys = on; prefs.edit().putBoolean(PrefKeys.NUMBER_KEYS, on).apply() }
    fun changeKeyNames(on: Boolean) { keyNames = on; prefs.edit().putBoolean(PrefKeys.KEY_NAMES, on).apply() }
    fun changeSwitchSides(on: Boolean) { switchSides = on; prefs.edit().putBoolean(PrefKeys.SWITCH_SIDES, on).apply() }
    fun changeTheme(new: ThemeChoice) { theme = new; prefs.edit().putString(PrefKeys.THEME, new.name).apply() }
    fun changeLayout(new: RemoteLayout) { layout = new; prefs.edit().putString(PrefKeys.LAYOUT, new.name).remove(PrefKeys.DPAD_TAPS).apply() }
}

/** The remote's colours: follow the phone, or always dark or always white. */
enum class ThemeChoice {
    SYSTEM, DARK, LIGHT;

    companion object {
        fun saved(name: String?): ThemeChoice = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}
