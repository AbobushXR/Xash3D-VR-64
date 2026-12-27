package su.xash.engine.ui.library

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import su.xash.engine.BuildConfig
import su.xash.engine.R
import su.xash.engine.adapters.GameAdapter
import su.xash.engine.databinding.FragmentLibraryBinding
import su.xash.engine.model.Game
import su.xash.engine.util.ControlsDialog
import su.xash.engine.util.HalfLifeDownloader
import su.xash.engine.util.Prefs
import su.xash.engine.util.showDownloadProgressDialog
import java.io.File


class LibraryFragment : Fragment(), MenuProvider {
	private var _binding: FragmentLibraryBinding? = null
	private val binding get() = _binding!!

	private val libraryViewModel: LibraryViewModel by activityViewModels()

	private val requiredPermissions = arrayOf(
		Manifest.permission.READ_EXTERNAL_STORAGE,
		Manifest.permission.WRITE_EXTERNAL_STORAGE
	)

	// The outcome is picked up by onResume, which checks the permissions again.
	private val requestPermissionLauncher = registerForActivityResult(
		ActivityResultContracts.RequestMultiplePermissions()
	) { }
	private val pickArchiveLauncher = registerForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uri -> if (uri != null) startArchiveImport(uri) }

	private fun checkStoragePermissions(): Boolean {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			if (!Environment.isExternalStorageManager()) {
				MaterialAlertDialogBuilder(requireContext()).apply {
					setTitle(R.string.file_access_required)
					setMessage(R.string.file_access_message)
					setPositiveButton(R.string.open_settings) { _, _ ->
						startActivity(
							Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).setData(
								Uri.fromParts("package", BuildConfig.APPLICATION_ID, null)
							)
						)
					}
					setNeutralButton(R.string.done_check_permissions) { _, _ ->
						if (checkStoragePermissions()) {
							libraryViewModel.reloadGames()
						}
					}
					setCancelable(false)
					show()

					return false
				}
			} else {
				return true
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			val permissionsNeeded = requiredPermissions.filter {
				ContextCompat.checkSelfPermission(
					requireContext(),
					it
				) != PackageManager.PERMISSION_GRANTED
			}.toTypedArray()

			if (!permissionsNeeded.isEmpty()) {
				val showRationale = permissionsNeeded.any {
					ActivityCompat.shouldShowRequestPermissionRationale(requireActivity(), it)
				}

				MaterialAlertDialogBuilder(requireContext()).apply {
					setTitle(R.string.external_storage_required)
					setMessage(R.string.external_storage_message)
					setPositiveButton(R.string.open_settings) { _, _ ->
						if (showRationale) {
							requestPermissionLauncher.launch(permissionsNeeded)
						} else {
							val intent =
								Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
									data =
										Uri.fromParts("package", requireContext().packageName, null)
								}
							startActivity(intent)
						}
					}
					setNeutralButton(R.string.done_check_permissions) { _, _ ->
						if (checkStoragePermissions()) {
							libraryViewModel.reloadGames()
						}
					}
					setCancelable(false)
					show()
				}

				return false
			} else {
				return true
			}
		} else {
			return true
		}
	}

	override fun onCreateView(
		inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
	): View {
		_binding = FragmentLibraryBinding.inflate(inflater, container, false)

		val adapter = GameAdapter(libraryViewModel)
		binding.gamesList.adapter = adapter

		requireActivity().addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.RESUMED)

		return binding.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		binding.swipeRefresh.setOnRefreshListener { libraryViewModel.reloadGames() }

		libraryViewModel.isReloading.observe(viewLifecycleOwner) {
			binding.swipeRefresh.isRefreshing = it
		}

		libraryViewModel.installedGames.observe(viewLifecycleOwner) {
			(binding.gamesList.adapter as GameAdapter).submitList(it)
		}
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
	}

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.menu_library, menu)
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
		when (menuItem.itemId) {
			R.id.action_settings -> {
				findNavController().navigate(R.id.action_libraryFragment_to_appSettingsFragment)
				return true
			}
			R.id.action_download_halflife -> {
				showHalfLifeDownloadDialog()
				return true
			}
			R.id.action_import_archive -> {
				MaterialAlertDialogBuilder(requireContext())
					.setTitle(R.string.import_archive)
					.setMessage(R.string.import_archive_message)
					.setPositiveButton(android.R.string.ok) { _, _ ->
						if (checkStoragePermissions()) pickArchiveLauncher.launch(arrayOf("*/*"))
					}
					.setNegativeButton(android.R.string.cancel, null)
					.show()
				return true
			}
			R.id.action_controls -> {
				ControlsDialog.show(requireContext()) { libraryViewModel.reloadGames() }
				return true
			}
		}

		return false
	}

	private fun startArchiveImport(uri: Uri) {
		val ctx = requireContext()
		val targetDir = Prefs.getGamePath(ctx)
		showDownloadProgressDialog(
			ctx = ctx,
			titleRes = R.string.importing_archive,
			cancelable = true,
			scope = viewLifecycleOwner.lifecycleScope,
			download = { onProgress ->
				runCatching {
					HalfLifeDownloader.extractArchive(ctx, uri, targetDir, onProgress)
				}
			},
			onSuccess = {
				libraryViewModel.reloadGames()
				showImportDoneDialog(ctx, targetDir.absolutePath)
			},
		)
	}
	private fun showImportDoneDialog(ctx: Context, importPath: String) {
		MaterialAlertDialogBuilder(ctx)
			.setTitle(R.string.import_archive_done_title)
			.setMessage(getString(R.string.import_archive_done_message, importPath))
			.setPositiveButton(android.R.string.ok) { _, _ ->
				showGameSettingsDialog(ctx)
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	/// Shows a dialog listing all installed games with their detected engine type,
	/// allowing the user to edit per-game launch arguments.
	private fun showGameSettingsDialog(ctx: Context) {
		val games = libraryViewModel.installedGames.value
		if (games == null || games.isEmpty()) return

		val items = games.mapIndexed { index, game ->
			"${game.title} [${game.engineTypeLabel}]"
		}.toTypedArray()

		var selectedIndex = 0

		MaterialAlertDialogBuilder(ctx)
			.setTitle("Выбери игру")
			.setSingleChoiceItems(items, 0) { _, which ->
				selectedIndex = which
			}
			.setPositiveButton("Далее") { _, _ ->
				showLaunchArgsEditor(ctx, games[selectedIndex])
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	/// Opens a text input dialog to edit launch arguments for a single game.
	private fun showLaunchArgsEditor(ctx: Context, game: Game) {
		val input = android.widget.EditText(ctx).apply {
			setText(game.launchArgs)
			setSingleLine()
		}

		MaterialAlertDialogBuilder(ctx)
			.setTitle("Аргументы запуска: ${game.title}")
			.setMessage("Текущий движок: ${game.engineTypeLabel}")
			.setView(input)
			.setPositiveButton("Сохранить") { _, _ ->
				game.launchArgs = input.text.toString()
				Toast.makeText(ctx, "Аргументы сохранены для ${game.title}", Toast.LENGTH_SHORT).show()
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun showHalfLifeDownloadDialog() {
		val packs = HalfLifeDownloader.packs
		val items = packs.map { "${it.name} (${it.sizeMb} МБ)" }.toTypedArray()

		MaterialAlertDialogBuilder(requireContext())
			.setTitle(R.string.download_half_life)
			.setMessage(R.string.download_half_life_message)
			.setItems(items) { _, which ->
				if (checkStoragePermissions())
					startHalfLifeDownload(packs[which])
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun startHalfLifeDownload(pack: HalfLifeDownloader.Pack) {
		val ctx = requireContext()
		val targetDir = Prefs.getGamePath(ctx)

		showDownloadProgressDialog(
			ctx = ctx,
			titleRes = R.string.downloading_half_life,
			cancelable = true,
			scope = viewLifecycleOwner.lifecycleScope,
			download = { onProgress ->
				runCatching {
					HalfLifeDownloader.downloadOrExtractFromAssets(ctx, pack, targetDir, onProgress)
				}
			},
			onSuccess = {
				libraryViewModel.reloadGames()
				MaterialAlertDialogBuilder(ctx)
					.setTitle(R.string.download_half_life_done_title)
					.setMessage(
						getString(
							R.string.download_half_life_done_message,
							pack.name,
							File(targetDir, "valve").absolutePath
						)
					)
					.setPositiveButton(android.R.string.ok, null)
					.show()
			},
		)
	}

	private var autoDownloadStarted = false

	override fun onResume() {
		super.onResume()

		// Games could be added with a file manager
		if (checkStoragePermissions()) {
			libraryViewModel.reloadGames()
			// Auto-download free Half-Life data if missing.
			val valve = File(Prefs.getGamePath(requireContext()), "valve")
			val hasData = valve.isDirectory && (File(valve, "gameinfo.txt").exists() || File(valve, "maps").exists())
			if (!hasData && !autoDownloadStarted) {
				autoDownloadStarted = true
				val pack = HalfLifeDownloader.packs.first()
				startHalfLifeDownload(pack)
			}
		}
	}
}
