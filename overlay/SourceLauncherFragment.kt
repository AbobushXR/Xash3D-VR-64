package su.xash.engine.util

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.fragment.app.Fragment
import su.xash.engine.R

class SourceLauncherFragment : Fragment() {

    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_source_launcher, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Список Source‑игр (Half‑Life 2, Garry’s Mod, CS:S и т.д.)
        val gameNames = resources.getStringArray(R.array.source_games_array)
        adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, gameNames)
        lvGames.adapter = adapter

        btnLaunch.setOnClickListener {
            val selected = lvGames.selectedItemPosition
            val game = gameNames[selected]
            launchGameVR(game)
        }

        btnBrowse.setOnClickListener {
            // TODO: файл‑пикер NSIS‑инсталлятора
        }
    }

    private fun launchGameVR(gameName: String) {
        val intent = android.content.Intent(requireContext(), su.xash.engine.EngineActivity::class.java)
        intent.putExtra("GAME", gameName)
        intent.putExtra("VR", true)
        startActivity(intent)
    }
}
