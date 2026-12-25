package su.xash.engine.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

// Downloads official free Half-Life demo packs (Valve shareware data,
// packaged for Xash3D) and unpacks them into the game data folder.
object HalfLifeDownloader {
	data class Pack(val name: String, val url: String, val sizeMb: Int)

	val packs = listOf(
		Pack("Half-Life: Uplink", "https://x8bitrain.github.io/webXash/hl/uplink.zip", 30),
		Pack("Half-Life: Day One", "https://x8bitrain.github.io/webXash/hl/dayone.zip", 79),
		Pack("Half-Life Deathmatch", "https://x8bitrain.github.io/webXash/hl/hldm.zip", 65),
	)

	suspend fun downloadAndExtract(
		context: Context,
		url: String,
		targetDir: File,
		onProgress: suspend (Long, Long) -> Unit,
	) = withContext(Dispatchers.IO) {
		targetDir.mkdirs()
		val tmp = File(context.cacheDir, "hl_pack.zip")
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

	private fun unzip(zip: File, targetDir: File) {
		val targetPath = targetDir.canonicalPath + File.separator

		ZipInputStream(zip.inputStream().buffered()).use { zis ->
			while (true) {
				val entry = zis.nextEntry ?: break
				val outFile = File(targetDir, entry.name)
				val destPath = outFile.canonicalPath
				if (!destPath.startsWith(targetPath))
					error("Bad zip entry: ${entry.name}")

				if (entry.isDirectory) {
					outFile.mkdirs()
				} else {
					outFile.parentFile?.mkdirs()
					FileOutputStream(outFile).use { out -> zis.copyTo(out, 64 * 1024) }
				}
				zis.closeEntry()
			}
		}
	}
}
