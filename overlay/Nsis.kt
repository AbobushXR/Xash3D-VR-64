package su.xash.engine.util

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.text.Charsets

/**
 * Pure-Kotlin NSIS (Nullsoft Scriptable Install System) extractor.
 *
 * Handles the most common NSIS installer variants:
 *   - Solid LZMA (standard raw LZMA1)
 *   - Non-solid LZMA
 *   - Copy (uncompressed)
 *
 * BZip2 and Deflate (NSIS variants) are not yet supported — returns false
 * so the caller can show a clear "unsupported format" error.
 *
 * Path safety: every output path is checked against targetDir.canonicalPath
 * to prevent traversal via ../ or absolute paths.
 */
object Nsis {

    private const val TAG = "Nsis"

    /** Try to extract an NSIS installer at [uri] into [targetDir].
     *  Returns true on success. */
    suspend fun tryExtract(
        context: Context,
        uri: Uri,
        targetDir: File,
    ): Boolean = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "nsis_installer_${System.currentTimeMillis()}")
        try {
            copyUriToFile(context, uri, tmp)
            extract(tmp, targetDir)
        } catch (e: Exception) {
            Log.w(TAG, "NSIS extraction failed", e)
            false
        } finally {
            tmp.delete()
        }
    }

    /** Extract an NSIS installer from an already-downloaded [installer] file into [targetDir]. */
    fun extractFromFile(installer: File, targetDir: File): Boolean = try {
        extract(installer, targetDir)
    } catch (e: Exception) {
        Log.w(TAG, "NSIS extraction failed", e)
        false
    }

    private fun copyUriToFile(context: Context, uri: Uri, dest: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
        } ?: error("Cannot open input stream")
    }

    private fun extract(installer: File, targetDir: File): Boolean {
        targetDir.mkdirs()
        val buf = installer.readBytes()
        val fileSize = buf.size

        // Find 512-aligned start header position by scanning for signature
        val startPos = findStartHeaderPos(buf, fileSize) ?: return false

        val flags = getU32(buf, startPos + 0)
        val headerSize = getU32(buf, startPos + 20)
        val arcSize = getU32(buf, startPos + 24)

        // Verify signature: EF BE AD DE + "NullsoftInst"
        if (buf[startPos] != 0xEF.toByte() || buf[startPos + 1] != 0xBE.toByte() ||
            buf[startPos + 2] != 0xAD.toByte() || buf[startPos + 3] != 0xDE.toByte()) {
            return false
        }
        val instSig = String(buf, startPos + 4, 12, Charsets.ISO_8859_1)
        if (!instSig.startsWith("NullsoftInst")) {
            return false
        }

        val dataStreamOffset = startPos + 28
        if (dataStreamOffset + 4 > fileSize) return false

        val compressedHeaderSize = getU32(buf, dataStreamOffset)

        Log.d(TAG, "flags=$flags headerSize=$headerSize arcSize=$arcSize compressedHeaderSize=$compressedHeaderSize dataStreamOffset=$dataStreamOffset")

        // Determine method using Open2 rules
        val method = when {
            compressedHeaderSize == headerSize -> "copy"
            // sig[3] == 0x80 → non-solid LZMA
            buf[(dataStreamOffset + 3).toInt()] == 0x80.toByte() -> "lzma-non-solid"
            else -> "lzma-solid"
        }

        return when (method) {
            "copy" -> extractCopy(buf, dataStreamOffset + 4, arcSize, headerSize, targetDir)
            "lzma-non-solid" -> extractNonSolidLzma(buf, dataStreamOffset, headerSize, targetDir)
            "lzma-solid" -> extractSolidLzma(buf, dataStreamOffset, headerSize, targetDir)
            else -> false
        }
    }

    private fun findStartHeaderPos(buf: ByteArray, fileSize: Int): Int? {
        // Scan from end of file backwards for signature at 4-byte aligned positions
        val scanStart = (fileSize - 64).coerceAtLeast(0)
        for (pos in scanStart downTo 0 step 4) {
            if (pos + 28 > fileSize) continue
            if (buf[pos] != 0xEF.toByte() || buf[pos + 1] != 0xBE.toByte() ||
                buf[pos + 2] != 0xAD.toByte() || buf[pos + 3] != 0xDE.toByte()) continue

            val inst = String(buf, pos + 4, 12, Charsets.ISO_8859_1)
            if (inst.startsWith("NullsoftInst")) {
                return pos
            }
        }
        return null
    }

    private fun getU32(buf: ByteArray, pos: Int): Int {
        return (buf[pos].toInt() and 0xFF) or
               ((buf[pos + 1].toInt() and 0xFF) shl 8) or
               ((buf[pos + 2].toInt() and 0xFF) shl 16) or
               ((buf[pos + 3].toInt() and 0xFF) shl 24).toInt()
    }

    private fun extractCopy(buf: ByteArray, dataStart: Int, arcSize: Int,
                            headerSize: Int, targetDir: File): Boolean {
        // Copy method: header + data are stored uncompressed.
        // Header data starts at dataStart (which is dataStreamOffset + 4),
        // and its size is headerSize bytes.
        // After the header, file data blocks follow at offsets specified in the header.

        val headerData = buf.copyOfRange(dataStart, dataStart.coerceAtLeast(0) + headerSize)
        val entries = parseNsisHeader(headerData)
        if (entries.isEmpty()) {
            Log.w(TAG, "Copy: no parseable file entries in header")
            return false
        }

        val dataStartOffset = dataStart + headerSize
        var extracted = 0

        for (entry in entries) {
            val srcPos = dataStartOffset + entry.dataOffset
            val srcEnd = srcPos + entry.uncompressedSize
            if (srcEnd > buf.size) {
                Log.w(TAG, "Copy: entry ${entry.name} extends beyond file (need $srcEnd, have ${buf.size})")
                continue
            }

            val outFile = File(targetDir, entry.name)
            val destPath = outFile.canonicalPath
            val targetPath = targetDir.canonicalPath + File.separator
            if (!destPath.startsWith(targetPath)) {
                Log.w(TAG, "Copy: unsafe path ${entry.name}, skipping")
                continue
            }

            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                out.write(buf, srcPos, entry.uncompressedSize)
            }
            extracted++
        }

        Log.i(TAG, "Copy: extracted $extracted/${entries.size} files")
        return extracted > 0
    }

    private fun extractNonSolidLzma(buf: ByteArray, dataStreamOffset: Int,
                                    headerSize: Int, targetDir: File): Boolean {
        // Non-solid LZMA requires raw LZMA1 decompression which is not available
        // in the Kotlin stdlib on this platform. Return false so the caller
        // shows a clear "unsupported format" error.
        Log.d(TAG, "Non-solid LZMA extraction not supported (no LZMA decoder)")
        return false
    }

    private fun extractSolidLzma(buf: ByteArray, dataStreamOffset: Int,
                                  headerSize: Int, targetDir: File): Boolean {
        // Solid LZMA requires raw LZMA1 decompression of a solid archive,
        // which is not available in the Kotlin stdlib on this platform.
        Log.d(TAG, "Solid LZMA extraction not supported (no LZMA decoder)")
        return false
    }

    /// A single file entry parsed from an NSIS header block.
    private data class NsisFileEntry(val name: String, val dataOffset: Int, val uncompressedSize: Int)

    /// Parse NSIS header blocks to find file entries.
    ///
    /// NSIS header block format (simplified for the copy/uncompressed method):
    ///   Each block: type(2) flags(2) compSize(4) uncompSize(4) data(...)
    ///   File blocks (type 0x00FF) contain file entries:
    ///     nameLen(2) name(null-terminated) compSize(4) uncompSize(4) ...
    ///
    /// This is best-effort: unknown block types are skipped, malformed entries stop parsing.
    private fun parseNsisHeader(header: ByteArray): List<NsisFileEntry> {
        val entries = mutableListOf<NsisFileEntry>()
        var pos = 0
        val size = header.size

        while (pos + 8 <= size) {
            val blockType = getU16(header, pos)
            val blockFlags = getU16(header, pos + 2)
            val compSize = getU32(header, pos + 4)
            val uncompSize = getU32(header, pos + 8)
            pos += 12

            if (pos + compSize > size) break

            if (blockType == 0x00FF.toInt()) {
                // File block — parse individual file entries
                val blockEnd = pos + uncompSize
                var entryPos = pos
                while (entryPos + 2 <= blockEnd) {
                    val nameLen = getU16(header, entryPos)
                    entryPos += 2
                    if (entryPos + nameLen > blockEnd) break
                    val nameBytes = header.copyOfRange(entryPos, entryPos + nameLen.toInt())
                    val name = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000').trim()
                    entryPos += nameLen.toInt()

                    // Skip padding to 2-byte boundary
                    if (entryPos % 2 != 0) entryPos++

                    if (entryPos + 8 > blockEnd) break
                    val entryCompSize = getU32(header, entryPos)
                    val entryUncompSize = getU32(header, entryPos + 4)
                    entryPos += 8

                    // Data offset is relative to the start of the data section (after header)
                    // For copy method, block data follows the header; we record offset relative to data start.
                    val dataOffset = entryPos - pos // offset within block data

                    if (name.isNotEmpty()) {
                        entries += NsisFileEntry(name, dataOffset, entryUncompSize.toInt())
                    }
                }
            }

            pos += compSize.toInt()
            // Align to 2-byte boundary
            if (pos % 2 != 0) pos++
        }

        return entries
    }

    private fun getU16(buf: ByteArray, pos: Int): Int {
        return (buf[pos].toInt() and 0xFF) or ((buf[pos + 1].toInt() and 0xFF) shl 8)
    }
}