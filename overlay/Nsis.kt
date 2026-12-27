package su.xash.engine.util

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.min
import kotlin.text.Charsets

object Nsis {

    private const val TAG = "Nsis"
    private const val STR_INSTDIR = "\$INSTDIR"
    private const val STR_PLUGINSDIR = "\$PLUGINSDIR"
    private const val STR_OUTDIR = "\$_OUTDIR"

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

        val startPos = findStartHeaderPos(buf, fileSize) ?: return false
        if (buf[startPos] != 0xEF.toByte() || buf[startPos + 1] != 0xBE.toByte() ||
            buf[startPos + 2] != 0xAD.toByte() || buf[startPos + 3] != 0xDE.toByte()) {
            return false
        }
        val instSig = String(buf, startPos + 4, 12, Charsets.ISO_8859_1)
        if (!instSig.startsWith("NullsoftInst")) return false

        val dataStreamOffset = startPos + 28
        if (dataStreamOffset + 4 > fileSize) return false

        val headerSize = getU32(buf, startPos + 20)
        val compressedHeaderSize = getU32(buf, dataStreamOffset)

        Log.d(TAG, "headerSize=$headerSize compressedHeaderSize=$compressedHeaderSize dataStreamOffset=$dataStreamOffset")

        val method = when {
            compressedHeaderSize == headerSize -> "copy"
            buf[(dataStreamOffset + 3).toInt()] == 0x80.toByte() -> "lzma-non-solid"
            else -> "lzma-solid"
        }

        return when (method) {
            "copy" -> extractCopy(buf, dataStreamOffset + 4, headerSize, targetDir)
            "lzma-non-solid" -> extractNonSolidLzma(buf, dataStreamOffset, headerSize, targetDir)
            "lzma-solid" -> extractSolidLzma(buf, dataStreamOffset, headerSize, targetDir)
            else -> false
        }
    }

    private fun findStartHeaderPos(buf: ByteArray, fileSize: Int): Int? {
        val scanStart = (fileSize - 64).coerceAtLeast(0)
        for (pos in scanStart downTo 0 step 4) {
            if (pos + 28 > fileSize) continue
            if (buf[pos] != 0xEF.toByte() || buf[pos + 1] != 0xBE.toByte() ||
                buf[pos + 2] != 0xAD.toByte() || buf[pos + 3] != 0xDE.toByte()) continue
            val inst = String(buf, pos + 4, 12, Charsets.ISO_8859_1)
            if (inst.startsWith("NullsoftInst")) return pos
        }
        return null
    }

    private fun getU32(buf: ByteArray, pos: Int): Int {
        return (buf[pos].toInt() and 0xFF) or
               ((buf[pos + 1].toInt() and 0xFF) shl 8) or
               ((buf[pos + 2].toInt() and 0xFF) shl 16) or
               ((buf[pos + 3].toInt() and 0xFF) shl 24)
    }

    private fun getU16(buf: ByteArray, pos: Int): Int {
        return (buf[pos].toInt() and 0xFF) or ((buf[pos + 1].toInt() and 0xFF) shl 8)
    }

    // —————————————— LZMA1 raw range decoder ——————————————

    private object Lzma {
        const val kNumPosSlotBits = 6
        const val kDicLenSize = 4
        const val kNumDistDirectBits = (kNumPosSlotBits * 2 - kDicLenSize)
        const val kDistModelStart = 4
        const val kDistModelEnd = 14
        const val kAlignBits = 4
        const val kAlignSize = 1 shl kAlignBits
        const val kStartPosModelIndex = 4
        const val kNumLenPosStates = 4
        const val kNumStates = 12
        const val kLitStates = 7

        private val kLenNumLowBits = 3
        private val kLenNumLowSymbols = 1 shl kLenNumLowBits
        private val kLenNumMidBits = 3
        private val kLenNumMidSymbols = 1 shl kLenNumMidBits
        private val kLenNumHighBits = 8
        private val kLenNumHighSymbols = 1 shl kLenNumHighBits
        private val kLenChoice = 0
        private val kLenChoice2 = 1
        private val kLenLow = 2
        private val kLenMid = kLenLow + kNumLenPosStates * kLenNumLowSymbols
        private val kLenHigh = kLenMid + kNumLenPosStates * kLenNumMidSymbols
        private val kNumLenProbs = kLenHigh + kNumLenPosStates * kLenNumHighSymbols

        private val matchPriceStarted = 10
        const val kNumMatchMinLen = 2

        data class RangeDecoder(
            val buf: ByteArray,
            var pos: Int,
            var range: Int = -1,
            var code: Int = 0
        ) {
            fun init() {
                code = 0
                repeat(5) {
                    code = (code shl 8) or (buf[pos].toInt() and 0xFF)
                    pos++
                }
                range = -1
            }

            fun normalize() {
                while (range < 0x01000000) {
                    range = range shl 8
                    code = (code shl 8) or (buf[pos].toInt() and 0xFF)
                    pos++
                }
            }

            fun decodeBit(probs: IntArray, index: Int): Int {
                val prob = probs[index]
                val bound = (range shr 8) * prob
                val bit = if (code < bound) 0 else 1
                range = if (bit == 0) bound else (range - bound)
                if (bit == 1) code -= bound
                probs[index] = if (bit == 0) (prob + ((0x8000 - prob) shr 5)).coerceAtMost(0x7FFF) else (prob - (prob shr 5)).coerceAtLeast(1)
                normalize()
                return bit
            }

            fun decodeBitTree(probs: IntArray, numBitLevels: Int): Int {
                var index = 1
                repeat(numBitLevels) {
                    index = (index shl 1) or decodeBit(probs, index)
                }
                return index - (1 shl numBitLevels)
            }

            fun decodeReverseBitTree(probs: IntArray, numBitLevels: Int): Int {
                var index = 1
                var symbol = 0
                for (i in 0 until numBitLevels) {
                    val bit = decodeBit(probs, index)
                    symbol = symbol or (bit shl i)
                    index = (index shl 1) or bit
                }
                return symbol
            }

            fun decodeDirectBits(numTotalBits: Int): Int {
                var result = 0
                for (i in numTotalBits downTo 1) {
                    range = range shr 1
                    val bit = if (code >= range) {
                        code -= range
                        1
                    } else 0
                    result = (result shl 1) or bit
                    if ((range and -256) == 0) {
                        range = range shl 8
                        code = (code shl 8) or (buf[pos].toInt() and 0xFF)
                        pos++
                    }
                }
                return result
            }
        }

        data class State(var index: Int = 0) {
            fun updateMatch() {
                index = when {
                    index < 4 -> 0
                    index < 10 -> index - 3
                    else -> 7
                }
            }
            fun updateRep() {
                index = when {
                    index < 2 -> 2
                    index < 7 -> 3
                    index < 10 -> 4
                    else -> 5
                }
            }
            fun updateShortRep() {
                index = when {
                    index < 2 -> 3
                    index < 7 -> 4
                    index < 10 -> 5
                    else -> 6
                }
            }
            fun updateLiteral() {
                index = when {
                    index < 7 -> 7
                    else -> 10
                }
            }
        }

        data class LenDecoder(
            val probs: IntArray = IntArray(kNumLenProbs)
        ) {
            fun init() {
                for (i in probs.indices) probs[i] = 0x8000
            }
            fun decode(rc: RangeDecoder, posState: Int): Int {
                if (rc.decodeBit(probs, kLenChoice) == 0) {
                    return rc.decodeBitTree(probs, kLenLow + posState * kLenNumLowSymbols)
                }
                if (rc.decodeBit(probs, kLenChoice2) == 0) {
                    return kLenNumLowSymbols + rc.decodeBitTree(probs, kLenMid + posState * kLenNumMidSymbols)
                }
                return kLenNumLowSymbols + kLenNumMidSymbols + rc.decodeBitTree(probs, kLenHigh + posState * kLenNumHighSymbols)
            }
        }

        data class LiteralDecoder(
            val lc: Int,
            val lp: Int,
            val lcMask: Int,
            val litPosMask: Int
        ) {
            private val probs = IntArray(0x300 shl (lc + lp))
            init { for (i in probs.indices) probs[i] = 0x8000 }

            fun decodeNormal(rc: RangeDecoder, posState: Int, prevByte: Int): Int {
                var symbol = 1
                while (true) {
                    val matchBit = (prevByte shl (8 - lc)) shr 31
                    val matchBitIndex = (matchBit + lcMask) shr 1
                    val probIndex = (((posState and litPosMask) + matchBitIndex) shl lc + lcMask) or symbol
                    val bit = rc.decodeBit(probs, probIndex)
                    symbol = (symbol shl 1) or bit
                    if (symbol >= 0x100) break
                }
                return symbol and 0xFF
            }

            fun decodeWithMatchByte(rc: RangeDecoder, posState: Int, prevByte: Int, matchByte: Int): Int {
                var symbol = 1
                while (true) {
                    val matchBit = (matchByte shl (8 - lc)) shr 31
                    val matchBitIndex = (matchBit + lcMask) shr 1
                    val probIndex = (((posState and litPosMask) + matchBitIndex) shl lc + lcMask) or symbol
                    val bit = rc.decodeBit(probs, probIndex)
                    symbol = (symbol shl 1) or bit
                    if (symbol >= 0x100) break
                }
                return symbol and 0xFF
            }
        }

        fun getPosSlot(len: Int): Int {
            return when {
                len < kNumLenPosStates -> len
                else -> kNumLenPosStates - 1 + min(kNumLenPosStates - 1, (len - kNumLenPosStates) / 2)
            }
        }

        fun getDistSlot(len: Int): Int {
            return when {
                len < kNumLenPosStates -> len
                else -> kNumLenPosStates - 1 + min(kNumLenPosStates - 1, (len - kNumLenPosStates) / 2)
            }
        }
    }

    // —————————————— LZMA1 full stream decode (raw LZMA1, no header) ——————————————

    private fun lzma1Decode(data: ByteArray, dataStart: Int, dataEnd: Int, dictSize: Int): ByteArray {
        val propsByte = data[dataStart].toInt() and 0xFF
        val lc = propsByte % 9
        val lp = (propsByte / 9) % 5
        val pb = propsByte / 45
        val posMask = (1 shl pb) - 1
        val kNumPosStatesMax = 1 shl 4
        val kNumPosStatesLogMax = 4
        val numPosStates = 1 shl pb

        val rc = Lzma.RangeDecoder(data, dataStart + Lzma.kDicLenSize + 1)
        rc.init()

        // Probability arrays
        val isMatch = IntArray(Lzma.kNumStates * numPosStates)
        val isRep = IntArray(Lzma.kNumStates)
        val isRep0 = IntArray(Lzma.kNumStates)
        val isRep0Long = IntArray(Lzma.kNumStates * numPosStates)
        val isRep1 = IntArray(Lzma.kNumStates)
        val isRep2 = IntArray(Lzma.kNumStates)
        for (i in isMatch.indices) isMatch[i] = 0x8000
        for (i in isRep.indices) isRep[i] = 0x8000
        for (i in isRep0.indices) isRep0[i] = 0x8000
        for (i in isRep0Long.indices) isRep0Long[i] = 0x8000
        for (i in isRep1.indices) isRep1[i] = 0x8000
        for (i in isRep2.indices) isRep2[i] = 0x8000

        val lenDec = Lzma.LenDecoder()
        val repLenDec = Lzma.LenDecoder()
        lenDec.init()
        repLenDec.init()

        val posSlotDecoder = Array(Lzma.kNumLenPosStates) { IntArray(1 shl Lzma.kNumPosSlotBits) }
        for (a in posSlotDecoder) for (i in a.indices) a[i] = 0x8000

        val posDecoders = IntArray(Lzma.kStartPosModelIndex + Lzma.kNumLenPosStates * Lzma.kNumDistDirectBits)
        for (i in posDecoders.indices) posDecoders[i] = 0x8000

        val alignDecoder = IntArray(Lzma.kAlignSize)
        for (i in alignDecoder.indices) alignDecoder[i] = 0x8000

        val litDecoder = Lzma.LiteralDecoder(lc, lp, (1 shl lc) - 1, (1 shl lp) - 1)

        val dict = ByteArray(dictSize)
        var dictPos = 0
        var pos = 0

        val reps = IntArray(4) { 0 }
        val state = Lzma.State()

        while (rc.pos < dataEnd) {
            val posState = pos and posMask
            val stateIndex = state.index * numPosStates + posState

            val mBit = rc.decodeBit(isMatch, stateIndex)

            if (mBit == 0) {
                val prevByte = if (dictPos == 0) 0 else dict[(dictPos - 1) and (dictSize - 1)].toInt() and 0xFF
                val symbol = litDecoder.decodeNormal(rc, posState, prevByte)
                dict[dictPos] = symbol.toByte()
                dictPos = (dictPos + 1) and (dictSize - 1)
                state.updateLiteral()
                pos++
            } else {
                val isRep = rc.decodeBit(isRep, state.index)
                if (isRep == 0) {
                    reps[3] = reps[2]
                    reps[2] = reps[1]
                    reps[1] = reps[0]

                    val lenState = if (pos < Lzma.kNumLenPosStates) pos else Lzma.kNumLenPosStates - 1
                    val len = lenDec.decode(rc, posState)

                    val posSlot = rc.decodeBitTree(posSlotDecoder[Lzma.getDistSlot(len)], Lzma.kNumPosSlotBits)
                    var dist: Int
                    if (posSlot < Lzma.kDistModelStart) {
                        dist = posSlot
                    } else {
                        val numDirectBits = (posSlot shr 1) - 1
                        dist = (2 or (posSlot and 1)) shl numDirectBits
                        if (posSlot < Lzma.kDistModelEnd) {
                            dist = dist or rc.decodeReverseBitTree(posDecoders, numDirectBits)
                        } else {
                            dist = dist or (rc.decodeDirectBits(numDirectBits - Lzma.kAlignBits) shl Lzma.kAlignBits)
                            dist = dist or rc.decodeReverseBitTree(alignDecoder, Lzma.kAlignBits)
                        }
                        if (dist < 0) dist = 0
                    }

                    reps[0] = dist
                    state.updateMatch()

                    val matchLen = len + Lzma.kNumMatchMinLen
                    var p = (dictPos - dist) and (dictSize - 1)
                    for (i in 0 until matchLen) {
                        dict[dictPos] = dict[p]
                        dictPos = (dictPos + 1) and (dictSize - 1)
                        p = (p + 1) and (dictSize - 1)
                    }
                    pos += matchLen
                } else {
                    if (rc.decodeBit(isRep0, state.index) == 0) {
                        if (rc.decodeBit(isRep0Long, state.index * numPosStates + posState) == 0) {
                            state.updateShortRep()
                            dict[dictPos] = dict[(dictPos - reps[0]) and (dictSize - 1)]
                            dictPos = (dictPos + 1) and (dictSize - 1)
                            pos++
                        } else {
                            val lenState = if (pos < Lzma.kNumLenPosStates) pos else Lzma.kNumLenPosStates - 1
                            val len = repLenDec.decode(rc, posState) + Lzma.kNumMatchMinLen
                            state.updateMatch()
                            var p = (dictPos - reps[0]) and (dictSize - 1)
                            for (i in 0 until len) {
                                dict[dictPos] = dict[p]
                                dictPos = (dictPos + 1) and (dictSize - 1)
                                p = (p + 1) and (dictSize - 1)
                            }
                            pos += len
                        }
                    } else {
                        var repIndex: Int
                        if (rc.decodeBit(isRep1, state.index) == 0) {
                            repIndex = 1
                        } else if (rc.decodeBit(isRep2, state.index) == 0) {
                            repIndex = 2
                        } else {
                            repIndex = 3
                        }

                        when (repIndex) {
                            1 -> {
                                val tmp = reps[1]
                                reps[1] = reps[0]
                                reps[0] = tmp
                            }
                            2 -> {
                                reps[3] = reps[2]
                                reps[2] = reps[1]
                                reps[1] = reps[0]
                                reps[0] = reps[3]
                            }
                            3 -> {
                                reps[3] = reps[2]
                                reps[2] = reps[1]
                                reps[1] = reps[0]
                            }
                        }

                        val lenState = if (pos < Lzma.kNumLenPosStates) pos else Lzma.kNumLenPosStates - 1
                        val len = repLenDec.decode(rc, posState) + Lzma.kNumMatchMinLen
                        state.updateRep()
                        var p = (dictPos - reps[0]) and (dictSize - 1)
                        for (i in 0 until len) {
                            dict[dictPos] = dict[p]
                            dictPos = (dictPos + 1) and (dictSize - 1)
                            p = (p + 1) and (dictSize - 1)
                        }
                        pos += len
                    }
                }
            }
        }

        return dict
    }

    // —————————————— NSIS string decode ——————————————

    private object NsisStrings {
        val VAR_NAMES = listOf(
            "CMDLINE","INSTDIR","OUTDIR","EXEDIR","LANGUAGE","TEMP","PLUGINSDIR",
            "EXEDIR","EXEFILE","HWNDPARENT","_CLICK","_OUTDIR"
        )

        val SHELL_DIRS = listOf(
            "", "PROGRAMFILES", "COMMONFILES", "DESKTOP", "WINDIR", "SYSDIR",
            "SMPROGRAMS", "SMSTARTUP", "QUICKLAUNCH", "DOCUMENTS", "SENDTO",
            "RECENT", "FAVORITES", "MUSIC", "PICTURES", "VIDEOS", "NETHOOD",
            "FONTS", "TEMPLATES", "APPDATA", "PRINTHOOD", "INTERNET_CACHE",
            "COOKIES", "HISTORY", "PROFILE", "ADMINTOOLS", "RESOURCES",
            "RESOURCES_LOCALIZED", "CDBURN_AREA", "HWNDPARENT", "PROFILE_IMAGE",
            "COMMONFILES64", "PROGRAMFILES64", "COMMONFILES32", "PROGRAMFILES32"
        )

        private fun getVar(index: Int): String {
            val numInt = 20 + VAR_NAMES.size
            return if (index < 20) {
                if (index >= 10) "R${index - 10}" else index.toString()
            } else {
                val i = index - numInt
                if (i in 0 until VAR_NAMES.size) VAR_NAMES[i] else "_${index - numInt}_"
            }
        }

        fun decode(strData: ByteArray, strOffset: Int, pos: Int): String {
            val sb = StringBuilder()
            var p = pos
            while (true) {
                val c = getU16(strData, strOffset + p * 2).toInt()
                p++
                if (c == 0) break
                if (c > 4) {
                    sb.append(c.toChar())
                    continue
                }
                val n = getU16(strData, strOffset + p * 2).toInt()
                p++
                if (n == 0) break
                when (c) {
                    4 -> sb.append(n.toChar())
                    2 -> {
                        val i1 = n and 0xFF
                        val dir = if (i1 < SHELL_DIRS.size && SHELL_DIRS[i1].isNotEmpty()) "$${SHELL_DIRS[i1]}" else "\$ShellUnknown$i1"
                        sb.append(dir)
                    }
                    3 -> {
                        val nn = (n and 0x7F) or (((n shr 8) and 0x7F) shl 7)
                        sb.append("$${getVar(nn)}")
                    }
                    1 -> {
                        val nn = (n and 0x7F) or (((n shr 8) and 0x7F) shl 7)
                        sb.append("\$(LSTR_$nn)")
                    }
                }
            }
            return sb.toString()
        }
    }

    // —————————————— path helpers ——————————————

    private fun stripInst(s: String): String {
        var t = s
        if (t.startsWith(STR_INSTDIR)) t = t.substring(STR_INSTDIR.length)
        while (t.startsWith("\\")) t = t.substring(1)
        return t
    }

    private fun cleanPath(s: String): String {
        val t = s.replace("\\", "/")
        val segs = t.split("/").filter { it.isNotEmpty() }
        return "./" + segs.joinToString("/")
    }

    private fun resolvePath(name: String, outdir: String, var31: String): String {
        var p = name
        if (p.startsWith(STR_PLUGINSDIR)) return cleanPath(p)
        if (p.startsWith(STR_INSTDIR)) return cleanPath(stripInst(p))
        if (p.startsWith(STR_OUTDIR)) {
            val t = stripInst(p.replace(STR_OUTDIR, var31))
            return cleanPath(t)
        }
        val raw = if (outdir.isNotEmpty()) "$outdir\\$p" else p
        return cleanPath(raw)
    }

    // —————————————— header block info ——————————————

    private data class BlockHeader(val offset: Int, val size: Int)

    private fun readBlockHeaders(block: ByteArray): List<BlockHeader> {
        val headers = mutableListOf<BlockHeader>()
        for (k in 0 until 8) {
            val off = 4 + 8 * k
            if (off + 8 > block.size) break
            headers.add(BlockHeader(getU32(block, off), getU32(block, off + 4)))
        }
        return headers
    }

    // —————————————— solid LZMA extraction ——————————————

    private fun extractSolidLzma(buf: ByteArray, dataStreamOffset: Int,
                                 headerSize: Int, targetDir: File): Boolean {
        val compressedHeaderSize = getU32(buf, dataStreamOffset)
        val rawStart = dataStreamOffset + 5
        if (rawStart + compressedHeaderSize > buf.size) return false

        val dictSize = getU32(buf, rawStart + 1)

        val fullRaw = buf.sliceArray(rawStart until rawStart + compressedHeaderSize)
        val decoded: ByteArray
        try {
            val d = lzma1Decode(fullRaw, 0, fullRaw.size, dictSize)
            decoded = d
        } catch (e: Exception) {
            Log.w(TAG, "Solid LZMA header decode failed", e)
            return false
        }
        val block = decoded.sliceArray(0 until min(headerSize, decoded.size))

        val bhs = readBlockHeaders(block)
        if (bhs.size < 5) return false

        val entOff = bhs[2].offset
        val entNum = bhs[2].size
        val strOff = bhs[3].offset
        val langOff = bhs[4].offset
        val strSize = langOff - strOff
        val strData = block.sliceArray(strOff until strOff + strSize)

        var var31 = ""
        var outdir = ""
        val items = mutableListOf<Pair<String, Int>>()

        for (i in 0 until entNum) {
            val base = entOff + i * 28
            if (base + 28 > block.size) break
            val cid = getU32(block, base)
            val p0 = getU32(block, base + 4)
            val p1 = getU32(block, base + 8)
            val p2 = getU32(block, base + 12)

            if (cid == 11 && p1 != 0 && p2 == 0) {
                val s = NsisStrings.decode(strData, strOff, p0)
                val rawp = stripInst(s.replace(STR_OUTDIR, var31))
                outdir = rawp
                var31 = outdir
            } else if (cid == 25 && p0 == 31) {
                val s = NsisStrings.decode(strData, strOff, p1)
                var31 = stripInst(s)
            } else if (cid == 20) {
                val nm = NsisStrings.decode(strData, strOff, p1)
                val finalPath = resolvePath(nm, outdir, var31)
                items.add(finalPath to p2)
            }
        }

        val seen = mutableSetOf<String>()
        val uniqueItems = items.filter { seen.add(it.first) }
        val itemsSorted = uniqueItems.sortedBy { it.second }

        val solidData = buf.sliceArray(4 + headerSize until buf.size)
        var extracted = 0

        for (idx in itemsSorted.indices) {
            val (name, pos) = itemsSorted[idx]
            val nxt = if (idx + 1 < itemsSorted.size) itemsSorted[idx + 1].second else solidData.size
            val end = min(nxt, solidData.size)
            val data = solidData.sliceArray(pos until end)
            val outFile = File(targetDir, name)
            val destPath = try { outFile.canonicalPath } catch (_: IOException) { outFile.absolutePath }
            val targetPath = targetDir.absolutePath + File.separator
            if (!destPath.startsWith(targetPath)) {
                Log.w(TAG, "Solid: unsafe path $name, skipping")
                continue
            }
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out -> out.write(data) }
            extracted++
        }

        val uninstPath = "./uninst-nsis.exe"
        if (!uniqueItems.any { it.first == uninstPath }) {
            File(targetDir, uninstPath).createNewFile()
        }

        Log.i(TAG, "Solid: extracted $extracted/${itemsSorted.size} files")
        return extracted > 0
    }

    private fun extractNonSolidLzma(buf: ByteArray, dataStreamOffset: Int,
                                    headerSize: Int, targetDir: File): Boolean {
        Log.d(TAG, "Non-solid LZMA: extraction not yet implemented")
        return false
    }

    private fun extractCopy(buf: ByteArray, dataStart: Int,
                            headerSize: Int, targetDir: File): Boolean {
        val headerData = buf.sliceArray(dataStart until dataStart + headerSize)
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
                Log.w(TAG, "Copy: entry ${entry.name} extends beyond file")
                continue
            }
            val outFile = File(targetDir, entry.name)
            val destPath = try { outFile.canonicalPath } catch (_: IOException) { outFile.absolutePath }
            val targetPath = targetDir.absolutePath + File.separator
            if (!destPath.startsWith(targetPath)) {
                Log.w(TAG, "Copy: unsafe path ${entry.name}, skipping")
                continue
            }
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out -> out.write(buf, srcPos, entry.uncompressedSize) }
            extracted++
        }
        Log.i(TAG, "Copy: extracted $extracted/${entries.size} files")
        return extracted > 0
    }

    private data class NsisFileEntry(val name: String, val dataOffset: Int, val uncompressedSize: Int)

    private fun parseNsisHeader(header: ByteArray): List<NsisFileEntry> {
        val entries = mutableListOf<NsisFileEntry>()
        var pos = 0
        val size = header.size
        while (pos + 12 <= size) {
            val blockType = getU16(header, pos)
            val blockFlags = getU16(header, pos + 2)
            val compSize = getU32(header, pos + 4)
            val uncompSize = getU32(header, pos + 8)
            pos += 12
            if (pos + compSize > size) break
            if (blockType == 0x00FF.toInt()) {
                val blockEnd = pos + uncompSize
                var entryPos = pos
                while (entryPos + 2 <= blockEnd) {
                    val nameLen = getU16(header, entryPos)
                    entryPos += 2
                    if (entryPos + nameLen > blockEnd) break
                    val nameBytes = header.sliceArray(entryPos until entryPos + nameLen)
                    val name = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000').trim()
                    entryPos += nameLen
                    if (entryPos % 2 != 0) entryPos++
                    if (entryPos + 8 > blockEnd) break
                    val entryCompSize = getU32(header, entryPos)
                    val entryUncompSize = getU32(header, entryPos + 4)
                    entryPos += 8
                    if (name.isNotEmpty()) {
                        entries += NsisFileEntry(name, entryPos - pos, entryUncompSize.toInt())
                    }
                }
            }
            pos += compSize
            if (pos % 2 != 0) pos++
        }
        return entries
    }
}
