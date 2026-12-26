package su.xash.engine.util

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object ControlsDialog {
	fun show(ctx: Context, onSaved: () -> Unit) {
		val density = ctx.resources.displayMetrics.density
		fun dp(v: Int) = (v * density).toInt()

		val layout = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(dp(20), dp(8), dp(20), dp(8))
		}

		val cbVr = CheckBox(ctx).apply {
			text = "VR-режим (шлем): 2 экрана, кнопки скрыты"
			isChecked = ControlsPrefs.getVr(ctx)
		}
		val cbGyro = CheckBox(ctx).apply {
			text = "Гироскоп (поворот головы)"
			isChecked = ControlsPrefs.getGyro(ctx)
		}
		val cbHands = CheckBox(ctx).apply {
			text = "Трекер рук (камера, только в VR)"
			isChecked = ControlsPrefs.getHandTrack(ctx)
		}
		layout.addView(cbVr)
		layout.addView(cbGyro)
		layout.addView(cbHands)

		layout.addView(TextView(ctx).apply {
			text = "Привязка кнопок (нажми на действие, чтобы сменить команду):"
			setPadding(0, dp(12), 0, dp(4))
			setTypeface(typeface, Typeface.BOLD)
		})

		val bindings = ControlsPrefs.buttons.associate { it.first to ControlsPrefs.getBinding(ctx, it.first) }.toMutableMap()

		for ((button, label) in ControlsPrefs.buttons) {
			val row = LinearLayout(ctx).apply {
				orientation = LinearLayout.HORIZONTAL
				gravity = Gravity.CENTER_VERTICAL
				setPadding(0, dp(4), 0, dp(4))
			}
			val name = TextView(ctx).apply {
				text = label
				layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
			}
			val value = TextView(ctx).apply {
				text = bindings[button] ?: ""
				setPadding(dp(8), dp(4), dp(8), dp(4))
				setTypeface(Typeface.MONOSPACE)
				setBackgroundColor(0x22808080)
				setOnClickListener {
					val next = ControlsPrefs.nextCommandFor(button, bindings[button] ?: "")
					bindings[button] = next
					text = next
				}
			}
			row.addView(name)
			row.addView(value)
			layout.addView(row)
		}

		layout.addView(TextView(ctx).apply {
			text = "VR вкл: два экрана для шлема, сенсорные кнопки скрыты, работают геймпад, гироскоп и руки Alyx. VR выкл: один экран и сенсорные кнопки.\nРуки Alyx: если включён трекер камеры, руки двигаются за реальными руками; без камеры руки остаются на месте, но управление работает.\nПривязки кнопок сохраняются при смене режима. После переключения перезапусти игру."
			setPadding(0, dp(10), 0, 0)
			textSize = 12f
		})

		val scroll = ScrollView(ctx).apply { addView(layout) }

		MaterialAlertDialogBuilder(ctx)
			.setTitle("VR и управление")
			.setView(scroll)
			.setPositiveButton("Сохранить") { _, _ ->
				ControlsPrefs.setVr(ctx, cbVr.isChecked)
				ControlsPrefs.setGyro(ctx, cbGyro.isChecked)
				ControlsPrefs.setTouch(ctx, !cbVr.isChecked)
				ControlsPrefs.setHandTrack(ctx, cbHands.isChecked)
				bindings.forEach { (button, command) -> ControlsPrefs.setBinding(ctx, button, command) }
				ControlsPrefs.writeTouchConfig(ctx)
				Toast.makeText(ctx, "Сохранено. Перезапусти игру.", Toast.LENGTH_SHORT).show()
				onSaved()
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}
}
