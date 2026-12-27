package su.xash.engine.util

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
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
			text = "Привязка кнопок: нажми на команду, чтобы сменить её; нажми на «клавиша», чтобы назначить реальную клавишу. Удержание кнопки = удержание клавиши."
			setPadding(0, dp(12), 0, dp(4))
			setTypeface(typeface, Typeface.BOLD)
		})

		val bindings = ControlsPrefs.buttons.associate { it.first to ControlsPrefs.getBinding(ctx, it.first) }.toMutableMap()
		val keys = ControlsPrefs.buttons.associate { it.first to ControlsPrefs.getKey(ctx, it.first) }.toMutableMap()

		for ((button, label) in ControlsPrefs.buttons) {
			val row = LinearLayout(ctx).apply {
				orientation = LinearLayout.VERTICAL
				setPadding(0, dp(6), 0, dp(2))
			}

			val top = LinearLayout(ctx).apply {
				orientation = LinearLayout.HORIZONTAL
				gravity = Gravity.CENTER_VERTICAL
			}
			val name = TextView(ctx).apply {
				text = label
				layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
			}
			val commandChip = TextView(ctx).apply {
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
			top.addView(name)
			top.addView(commandChip)
			row.addView(top)

			val keyRow = LinearLayout(ctx).apply {
				orientation = LinearLayout.HORIZONTAL
				gravity = Gravity.CENTER_VERTICAL
				setPadding(dp(24), 0, 0, dp(2))
			}
			val keyLabel = TextView(ctx).apply {
				text = "клавиша"
				textSize = 12f
				setTextColor(0xFF666666.toInt())
			}
			val keyChip = TextView(ctx).apply {
				setPadding(dp(8), dp(2), dp(8), dp(2))
				setTypeface(Typeface.MONOSPACE)
				setBackgroundColor(0x22808080)
			}
			fun updateKeyText() {
				val key = keys[button] ?: ""
				keyChip.text = if (key.isEmpty()) "— не задано" else key
			}
			updateKeyText()
			keyChip.setOnClickListener {
				showKeyPicker(ctx, label, keys[button] ?: "") { newKey ->
					keys[button] = newKey
					updateKeyText()
				}
			}
			keyRow.addView(keyLabel)
			keyRow.addView(keyChip)
			row.addView(keyRow)
			layout.addView(row)
		}

		layout.addView(TextView(ctx).apply {
			text = "VR вкл: два экрана для шлема, сенсорные кнопки скрыты, работают геймпад, гироскоп и руки Alyx. VR выкл: один экран и сенсорные кнопки.\nРуки Alyx: если включён трекер камеры, руки двигаются за реальными руками; без камеры руки остаются на месте, но управление работает.\nКлавиша имеет приоритет над командой; чтобы сменить команду, сначала очисти клавишу (кнопка «Очистить»).\nИмена клавиш: одна буква или цифра, SPACE, SHIFT, CTRL, ALT, ENTER, KP_ENTER и т. п.\nПривязки кнопок сохраняются при смене режима. После переключения перезапусти игру."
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
				keys.forEach { (button, key) -> ControlsPrefs.setKey(ctx, button, key) }
				ControlsPrefs.writeTouchConfig(ctx)
				Toast.makeText(ctx, "Сохранено. Перезапусти игру.", Toast.LENGTH_SHORT).show()
				onSaved()
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun showKeyPicker(ctx: Context, label: String, current: String, onPick: (String) -> Unit) {
		val density = ctx.resources.displayMetrics.density
		fun dp(v: Int) = (v * density).toInt()

		val dialogLayout = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(dp(24), dp(16), dp(24), dp(8))
		}
		dialogLayout.addView(TextView(ctx).apply {
			text = "Клавиша для «$label»"
			setTypeface(typeface, Typeface.BOLD)
			setPadding(0, 0, 0, dp(6))
		})
		dialogLayout.addView(TextView(ctx).apply {
			text = "Впиши имя клавиши: одна буква или цифра, SPACE, SHIFT, CTRL, ALT, ENTER, KP_ENTER и т. п."
			textSize = 12f
			setPadding(0, 0, 0, dp(8))
		})
		val input = EditText(ctx).apply {
			setText(current)
			hint = "e, SPACE, SHIFT, KP_ENTER"
			setSingleLine(true)
			maxLines = 1
			inputType = InputType.TYPE_CLASS_TEXT
		}
		dialogLayout.addView(input)

		MaterialAlertDialogBuilder(ctx)
			.setView(dialogLayout)
			.setPositiveButton("Выбрать") { _, _ -> onPick(input.text.toString()) }
			.setNeutralButton("Очистить") { _, _ -> onPick("") }
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}
}