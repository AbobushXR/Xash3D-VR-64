package su.xash.engine.util

class TouchKeyHandler {
    // Реализация bindkey_<button> + touch.cfg
    // Мапит тач‑нажатия на физические клавиши down/up
    private val keyMap = mutableMapOf<String, Int>()

    fun bindKey(button: String, keyCode: Int) {
        keyMap[button] = keyCode
    }

    fun onTouch(button: String, down: Boolean) {
        val keyCode = keyMap[button] ?: android.view.KeyEvent.KEYCODE_BACK
        if (down) {
            // симуляция KEY_DOWN
        } else {
            // симуляция KEY_UP
        }
    }
}
