package su.xash.engine.util

import android.content.Context
import java.io.File

object ControlsPrefs {
	private const val PREFS = "vr_controls"
	const val KEY_VR = "vr_stereo"
	const val KEY_GYRO = "gyro_enable"
	const val KEY_TOUCH = "touch_enable"
	const val KEY_HANDS = "vr_hands_track"

	val buttons = listOf(
		"attack" to "Огонь",
		"attack2" to "Альт. огонь",
		"jump" to "Прыжок",
		"duck" to "Присесть",
		"use" to "Использовать",
		"reload" to "Перезарядка",
		"flashlight" to "Фонарик",
		"menu" to "Меню"
	)

	val commands = listOf(
		"+attack", "+attack2", "+jump", "+duck", "+use", "+reload",
		"impulse 100", "invnext", "invprev", "cancelselect", "+showscores",
		"savequick", "loadquick", "messagemode", "impulse 201", "+voicerecord"
	)

	private val defaultBindings = mapOf(
		"attack" to "+attack",
		"attack2" to "+attack2",
		"jump" to "+jump",
		"duck" to "+duck",
		"use" to "+use",
		"reload" to "+reload",
		"flashlight" to "impulse 100",
		"menu" to "cancelselect"
	)

	private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

	private fun getBool(ctx: Context, key: String, def: Boolean) = prefs(ctx).getBoolean(key, def)
	private fun setBool(ctx: Context, key: String, value: Boolean) {
		prefs(ctx).edit().putBoolean(key, value).apply()
	}

	fun getVr(ctx: Context) = getBool(ctx, KEY_VR, true)
	fun setVr(ctx: Context, v: Boolean) = setBool(ctx, KEY_VR, v)
	fun getGyro(ctx: Context) = getBool(ctx, KEY_GYRO, true)
	fun setGyro(ctx: Context, v: Boolean) = setBool(ctx, KEY_GYRO, v)
	// Screen mode drives touch: VR = split screen without on-screen buttons, regular = one screen with buttons.
	fun getTouch(ctx: Context) = getBool(ctx, KEY_TOUCH, !getVr(ctx))
	fun setTouch(ctx: Context, v: Boolean) = setBool(ctx, KEY_TOUCH, v)
	@JvmStatic
	fun getHandTrack(ctx: Context) = getVr(ctx) && getBool(ctx, KEY_HANDS, true)
	fun setHandTrack(ctx: Context, v: Boolean) = setBool(ctx, KEY_HANDS, v)

	fun getBinding(ctx: Context, button: String): String {
		val def = defaultBindings[button] ?: "+attack"
		return prefs(ctx).getString("bind_$button", def) ?: def
	}

	fun setBinding(ctx: Context, button: String, command: String) {
		prefs(ctx).edit().putString("bind_$button", command).apply()
	}

	fun nextCommandFor(button: String, current: String): String {
		val list = commands
		val idx = list.indexOf(current)
		return if (idx < 0) list.first() else list[(idx + 1) % list.size]
	}

	fun getLaunchArgs(ctx: Context): String {
		// VR on: split stereo, touch controls off, camera hands on. VR off: single screen with touch buttons.
		val vr = getVr(ctx)
		val gyro = if (getGyro(ctx)) 1 else 0
		val touch = if (vr) 0 else 1
		val hands = if (vr) 1 else 0
		val track = if (vr && getHandTrack(ctx)) 1 else 0
		val vrInt = if (vr) 1 else 0
		return " +vr_stereo $vrInt +gyro_enable $gyro +touch_enable $touch +vr_hands $hands +vr_hands_track $track"
	}

	fun buildTouchConfig(ctx: Context): String {
		fun b(n: String) = getBinding(ctx, n)
		return buildString {
			appendLine("touch_removeall")
			appendLine("touch_grid_enable 0")
			appendLine("touch_nonlinear_look 0")
			appendLine("look_filter 0")
			appendLine("touch_aspectratio 0")
			appendLine("touch_addbutton \"move\" \"gfx/touch/stick_ring\" \"_joy\" 0.060 0.600 0.240 0.920 255 255 255 200 2048 1")
			appendLine("touch_addbutton \"look\" \"gfx/touch/stick_ring\" \"_look\" 0.700 0.600 0.880 0.920 255 255 255 200 0 1")
			appendLine("touch_addbutton \"invprev\" \"gfx/touch/prev\" \"invprev\" 0.020 0.240 0.090 0.364444 255 255 255 200 0 1")
			appendLine("touch_addbutton \"invnext\" \"gfx/touch/next\" \"invnext\" 0.105 0.240 0.175 0.364444 255 255 255 200 0 1")
			appendLine("touch_addbutton \"reload\" \"gfx/touch/reload\" \"${b("reload")}\" 0.560 0.340 0.640 0.482222 255 255 255 200 0 1")
			appendLine("touch_addbutton \"use\" \"gfx/touch/use\" \"${b("use")}\" 0.680 0.340 0.760 0.482222 255 255 255 200 0 1")
			appendLine("touch_addbutton \"jump\" \"gfx/touch/jump\" \"${b("jump")}\" 0.915 0.640 0.990 0.773333 255 255 255 200 0 1")
			appendLine("touch_addbutton \"attack\" \"gfx/touch/fire\" \"${b("attack")}\" 0.890 0.360 0.995 0.546667 255 255 255 200 0 1")
			appendLine("touch_addbutton \"attack2\" \"gfx/touch/alt_fire\" \"${b("attack2")}\" 0.795 0.340 0.875 0.482222 255 255 255 200 0 1")
			appendLine("touch_addbutton \"duck\" \"gfx/touch/crouch\" \"${b("duck")}\" 0.915 0.860 0.990 0.993333 255 255 255 200 0 1")
			appendLine("touch_addbutton \"menu\" \"gfx/touch/menu\" \"${b("menu")}\" 0.020 0.020 0.090 0.144444 255 255 255 200 0 1")
			appendLine("touch_addbutton \"edit\" \"gfx/touch/settings\" \"touch_enableedit\" 0.105 0.020 0.175 0.144444 255 255 255 200 32 1")
			appendLine("touch_addbutton \"show_numbers\" \"gfx/touch/weapons\" \"exec touch_default/numbers.cfg\" 0.400 0.020 0.470 0.144444 255 255 255 200 0 1")
			appendLine("touch_addbutton \"flashlight\" \"gfx/touch/flashlight\" \"${b("flashlight")}\" 0.915 0.020 0.985 0.144444 255 255 255 200 0 1")
			appendLine("touch_addbutton \"loadquick\" \"gfx/touch/load\" \"loadquick\" 0.745 0.020 0.815 0.144444 255 255 255 200 16 1")
			appendLine("touch_addbutton \"savequick\" \"gfx/touch/save\" \"savequick\" 0.830 0.020 0.900 0.144444 255 255 255 200 16 1")
			appendLine("touch_roundall")
		}
	}

	fun writeTouchConfig(ctx: Context) {
		val root = Prefs.getGamePath(ctx)
		if (!root.isDirectory)
			return
		val config = buildTouchConfig(ctx)
		root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
			if (File(dir, "liblist.gam").exists() || File(dir, "gameinfo.txt").exists()) {
				try {
					File(dir, "touch.cfg").writeText(config)
				} catch (_: Exception) {
				}
			}
		}
	}
}
