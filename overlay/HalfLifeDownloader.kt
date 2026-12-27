package su.xash.engine.util

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import su.xash.engine.R
import kotlin.text.Charsets
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

// Downloads official free Half-Life demo packs (Valve shareware data,
// packaged for Xash3D) and unpacks them into the game data folder.
object HalfLifeDownloader {
	data class Pack(val name: String, val assetName: String, val sizeMb: Int)

	val packs = listOf(
		Pack("Half-Life: Uplink", "uplink.zip", 30),
		Pack("Half-Life: Day One", "dayone.zip", 79),
		Pack("Half-Life Deathmatch", "hldm.zip", 65),
	)

	// Try to extract a pack from bundled APK assets first; falls back to network download.
	suspend fun downloadOrExtractFromAssets(
		context: Context,
		pack: Pack,
		targetDir: File,
		onProgress: suspend (Long, Long) -> Unit,
	) = withContext(Dispatchers.IO) {
		targetDir.mkdirs()
		try {
			extractFromAssets(context, pack.assetName, targetDir, onProgress)
			ControlsPrefs.writeTouchConfig(context)
			return@withContext
		} catch (_: Exception) {
			// asset extract failed — fall through to network download
		}
		downloadAndExtract(context, pack.name, targetDir, onProgress)
	}

	suspend fun downloadAndExtract(
		context: Context,
		name: String,
		targetDir: File,
		onProgress: suspend (Long, Long) -> Unit,
	) = withContext(Dispatchers.IO) {
		targetDir.mkdirs()
		val tmp = File(context.cacheDir, "hl_pack.zip")
		val url = "https://x8bitrain.github.io/webXash/hl/${name.replace(" ", "").lowercase()}.zip"
		var conn: HttpURLConnection? = null

		try {
			var current = URL(url)
			var redirects = 0

			while (true) {
				conn = (current.openConnection() as HttpURLConnection).apply {
					instanceFollowRedirects = false
					connectTimeout = 20000
					readTimeout = 30000
					setRequestProperty("User-Agent", "Xash3D-VR")
				}

				val code = conn.responseCode
				if (code in 300..399) {
					val location = conn.getHeaderField("Location") ?: error("HTTP $code")
					conn.disconnect()
					current = URL(current, location)
					if (++redirects > 8) error("Too many redirects")
					continue
				}
				if (code != 200) error("HTTP $code")
				break
			}

			val total = conn!!.contentLengthLong
			var downloaded = 0L
			var lastUpdate = 0L

			conn!!.inputStream.use { input ->
				FileOutputStream(tmp).use { out ->
					val buf = ByteArray(64 * 1024)
					while (true) {
						val n = input.read(buf)
						if (n < 0) break
						out.write(buf, 0, n)
						downloaded += n
						val now = System.currentTimeMillis()
						if (now - lastUpdate > 200L) {
							lastUpdate = now
							withContext(Dispatchers.Main) { onProgress(downloaded, total) }
						}
					}
				}
			}

			withContext(Dispatchers.Main) { onProgress(downloaded, total) }
			unzip(tmp, targetDir)
			ControlsPrefs.writeTouchConfig(context)
		} finally {
			conn?.disconnect()
			if (tmp.exists()) tmp.delete()
		}
	}

	// Extract a pack directly from APK assets (no network needed).
	suspend fun extractFromAssets(
		context: Context,
		assetName: String,
		targetDir: File,
		onProgress: suspend (Long, Long) -> Unit,
	) = withContext(Dispatchers.IO) {
		targetDir.mkdirs()
		val assetPath = "hl/$assetName"
		val total = runCatching { context.assets.openFd(assetPath).use { it.length } }.getOrDefault(-1L)
		var downloaded = 0L
		var lastUpdate = 0L
		onProgress(0, total)
		val tmp = File(context.cacheDir, "hl_pack.zip")
		FileOutputStream(tmp).use { out ->
			context.assets.open(assetPath).use { input ->
				val buf = ByteArray(64 * 1024)
				while (true) {
					val n = input.read(buf)
					if (n < 0) break
					out.write(buf, 0, n)
					downloaded += n
					val now = System.currentTimeMillis()
					if (now - lastUpdate > 200L) {
						lastUpdate = now
						withContext(Dispatchers.Main) { onProgress(downloaded, total) }
					}
				}
			}
		}
		unzip(tmp, targetDir)
		tmp.delete()
	}

	// Extract a user-picked archive (zip with valve/ folder, or another port's APK, or .exe NSIS installer).
	suspend fun extractArchive(
		context: Context,
		uri: android.net.Uri,
		targetDir: File,
		onProgress: suspend (Long, Long) -> Unit,
	) = withContext(Dispatchers.IO) {
		targetDir.mkdirs()
		val tmp = File(context.cacheDir, "hl_import.zip")

		try {
			val total = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
			val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open file")
			var done = 0L
			var last = 0L

			input.use { ins ->
				FileOutputStream(tmp).use { out ->
					val buf = ByteArray(64 * 1024)
					while (true) {
						val n = ins.read(buf)
						if (n < 0) break
						out.write(buf, 0, n)
						done += n
						val now = System.currentTimeMillis()
						if (now - last > 200L) {
							last = now
							withContext(Dispatchers.Main) { onProgress(done, total) }
						}
					}
				}
			}

			withContext(Dispatchers.Main) { onProgress(done, total) }
			// Detect NSIS installer by content (MZ + "NullsoftInst") or by extension;
			// otherwise treat as zip/APK.
			val isExe = uri.toString().lowercase().endsWith(".exe") || isNsisFile(tmp)
			if (isExe) {
				if (!Nsis.extractFromFile(tmp, targetDir)) {
					error("Этот .exe не является поддерживаемым NSIS-установщиком (InnoSetup или другие форматы не поддерживаются)")
				}
			} else {
				unzip(tmp, targetDir)
			}
			ControlsPrefs.writeTouchConfig(context)

			// After extraction, check what kind of game was imported and show appropriate message
			detectAndAnnounceEngineType(context, targetDir)
		} finally {
			if (tmp.exists()) tmp.delete()
		}
	}

	/** True if [f] looks like an NSIS installer: MZ header + "NullsoftInst" signature in first 2 MB. */
	private fun isNsisFile(f: File): Boolean {
		if (!f.exists() || f.length() < 64) return false
		f.inputStream().use { ins ->
			val buf = ByteArray(minOf(f.length(), 2 * 1024 * 1024L).toInt())
			var off = 0
			while (off < buf.size) {
				val n = ins.read(buf, off, buf.size - off)
				if (n < 0) break
				off += n
			}
			if (buf[0] != 'M'.code.toByte() || buf[1] != 'Z'.code.toByte()) return false
			val sig = "NullsoftInst".toByteArray(Charsets.ISO_8859_1)
			var i = 0
			while (i + sig.size <= off) {
				if (buf[i] == 0xEF.toByte() && buf[i + 1] == 0xBE.toByte() &&
					buf[i + 2] == 0xAD.toByte() && buf[i + 3] == 0xDE.toByte()) {
					var match = true
					for (j in sig.indices) if (buf[i + 4 + j] != sig[j]) { match = false; break }
					if (match) return true
				}
				i += 4
			}
			return false
		}
	}

	// After import, detect GoldSrc vs Source engine and announce it to the user.
	private suspend fun detectAndAnnounceEngineType(context: Context, targetDir: File) {
		val engineType = if (File(targetDir, "liblist.gam").exists()) {
			"goldsrc"
		} else if (File(targetDir, "gameinfo.txt").exists()) {
			"source"
		} else {
			"unknown"
		}

		val message = when (engineType) {
			"goldsrc" -> context.getString(R.string.import_detected_goldsrc)
			"source" -> context.getString(R.string.import_detected_source)
			else -> context.getString(R.string.import_detected_unknown)
		}

		withContext(Dispatchers.Main) {
			Toast.makeText(context, message, Toast.LENGTH_LONG).show()
		}
	}

	// Drop APK-only entries and the assets/ prefix when the archive is another port's APK.
	private fun unzip(zip: File, targetDir: File) {
		val targetPath = targetDir.canonicalPath + File.separator
		val junkDirs = listOf("META-INF/", "res/", "lib/", "kotlin/", "org/", "com/", "__MACOSX/")
		val junkFiles = listOf("AndroidManifest.xml", "resources.arsc")

		ZipInputStream(zip.inputStream().buffered()).use { zis ->
			while (true) {
				val entry = zis.nextEntry ?: break
				var name = entry.name.replace('\\', '/')
				if (name.startsWith("assets/")) name = name.substring(7)
				val base = name.substringAfterLast('/')
				val skip = name.isEmpty() || junkDirs.any { name.startsWith(it) } ||
					name in junkFiles || (base.startsWith("classes") && base.endsWith(".dex"))
				if (!skip) {
					val outFile = File(targetDir, name)
					val destPath = outFile.canonicalPath
					if (!destPath.startsWith(targetPath))
						error("Bad zip entry: ${entry.name}")

					if (entry.isDirectory || name.endsWith("/")) {
						outFile.mkdirs()
					} else {
						outFile.parentFile?.mkdirs()
						FileOutputStream(outFile).use { out -> zis.copyTo(out, 64 * 1024) }
					}
				}
				zis.closeEntry()
			}
		}
	}
}
