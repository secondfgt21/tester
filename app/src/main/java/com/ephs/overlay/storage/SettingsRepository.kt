package com.ephs.overlay.storage

import android.content.Context
import android.content.SharedPreferences
import com.ephs.overlay.menu.MenuSize
import com.ephs.overlay.menu.ModMenuSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object SettingsRepository {
    private const val PREFS_NAME = "ephs_mod_menu_prefs"
    private const val KEY_BUBBLE_VISIBLE = "bubble_visible"
    private const val KEY_MENU_OPACITY = "menu_opacity"
    private const val KEY_MENU_SIZE = "menu_size"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"
    private const val KEY_LAST_EXPANDED = "last_expanded"

    private val lock = Any()
    @Volatile
    private var loaded = false

    private val _settings = MutableStateFlow(ModMenuSettings())
    val settings: StateFlow<ModMenuSettings> = _settings.asStateFlow()

    fun load(context: Context): ModMenuSettings {
        synchronized(lock) {
            if (loaded) {
                return _settings.value
            }
            val prefs = prefs(context)
            val current = ModMenuSettings(
                bubbleVisible = prefs.getBoolean(KEY_BUBBLE_VISIBLE, true),
                menuOpacity = prefs.getFloat(KEY_MENU_OPACITY, ModMenuSettings.DEFAULT_OPACITY)
                    .coerceIn(ModMenuSettings.MIN_OPACITY, ModMenuSettings.MAX_OPACITY),
                menuSize = MenuSize.fromName(prefs.getString(KEY_MENU_SIZE, MenuSize.MEDIUM.name)),
                bubbleX = prefs.getInt(KEY_BUBBLE_X, ModMenuSettings.UNSET_COORD),
                bubbleY = prefs.getInt(KEY_BUBBLE_Y, ModMenuSettings.UNSET_COORD),
                lastExpanded = prefs.getBoolean(KEY_LAST_EXPANDED, false)
            )
            _settings.value = current
            loaded = true
            return current
        }
    }

    fun setBubbleVisible(context: Context, visible: Boolean): ModMenuSettings {
        return update(context) { it.copy(bubbleVisible = visible) }
    }

    fun setMenuOpacity(context: Context, opacity: Float): ModMenuSettings {
        val clamped = opacity.coerceIn(ModMenuSettings.MIN_OPACITY, ModMenuSettings.MAX_OPACITY)
        return update(context) { it.copy(menuOpacity = clamped) }
    }

    fun setMenuSize(context: Context, size: MenuSize): ModMenuSettings {
        return update(context) { it.copy(menuSize = size) }
    }

    fun saveBubblePosition(context: Context, x: Int, y: Int): ModMenuSettings {
        return update(context) { it.copy(bubbleX = x, bubbleY = y) }
    }

    fun resetBubblePosition(context: Context): ModMenuSettings {
        return update(context) {
            it.copy(
                bubbleX = ModMenuSettings.UNSET_COORD,
                bubbleY = ModMenuSettings.UNSET_COORD
            )
        }
    }

    fun setLastExpanded(context: Context, expanded: Boolean): ModMenuSettings {
        return update(context) { it.copy(lastExpanded = expanded) }
    }

    private fun update(
        context: Context,
        transform: (ModMenuSettings) -> ModMenuSettings
    ): ModMenuSettings {
        synchronized(lock) {
            if (!loaded) {
                load(context)
            }
            val next = transform(_settings.value)
            _settings.value = next
            prefs(context).edit()
                .putBoolean(KEY_BUBBLE_VISIBLE, next.bubbleVisible)
                .putFloat(KEY_MENU_OPACITY, next.menuOpacity)
                .putString(KEY_MENU_SIZE, next.menuSize.name)
                .putInt(KEY_BUBBLE_X, next.bubbleX)
                .putInt(KEY_BUBBLE_Y, next.bubbleY)
                .putBoolean(KEY_LAST_EXPANDED, next.lastExpanded)
                .apply()
            return next
        }
    }

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
}
