package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Composable
fun QrCodeView(
    data: String,
    modifier: Modifier = Modifier.size(200.dp),
    qrColor: Color = Color.Black,
    backgroundColor: Color = Color.White
) {
    val modules = remember(data) {
        IsoQrEncoder.encodeByteModeLevelL(data)
    }

    Canvas(modifier = modifier) {
        val n = modules.size
        val quietZone = 2
        val totalCells = n + quietZone * 2
        val moduleSize = size.minDimension / totalCells.toFloat()
        val offsetX = (size.width - moduleSize * totalCells) / 2f
        val offsetY = (size.height - moduleSize * totalCells) / 2f

        drawRect(color = backgroundColor, size = size)

        for (row in 0 until n) {
            for (col in 0 until n) {
                if (modules[row][col]) {
                    drawRect(
                        color = qrColor,
                        topLeft = Offset(
                            offsetX + (col + quietZone) * moduleSize,
                            offsetY + (row + quietZone) * moduleSize
                        ),
                        size = Size(moduleSize + 0.5f, moduleSize + 0.5f)
                    )
                }
            }
        }
    }
}

/**
 * Pure-Kotlin ISO/IEC 18004 Byte-mode QR Code encoder (Error Correction Level L, Versions 1..12).
 * Produces genuinely scannable QR codes for `p2pconnect://add?ip=...&name=...&pub=...` payloads
 * without external binary dependencies.
 */
private object IsoQrEncoder {

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val group1Blocks: Int,
        val group1DataCodewords: Int,
        val group2Blocks: Int = 0,
        val group2DataCodewords: Int = 0
    ) {
        val dataCodewords: Int get() = group1Blocks * group1DataCodewords + group2Blocks * group2DataCodewords
        val size: Int get() = 17 + 4 * version
    }

    // ISO/IEC 18004 Table 9 for Error Correction Level L (Versions 1..12, capacity up to 367 bytes)
    private val VERSION_SPECS_L = listOf(
        VersionSpec(1, 26, 7, 1, 19),
        VersionSpec(2, 44, 10, 1, 34),
        VersionSpec(3, 70, 15, 1, 55),
        VersionSpec(4, 100, 20, 1, 80),
        VersionSpec(5, 134, 26, 1, 108),
        VersionSpec(6, 172, 18, 2, 68),
        VersionSpec(7, 196, 20, 2, 78),
        VersionSpec(8, 242, 24, 2, 97),
        VersionSpec(9, 292, 30, 2, 116),
        VersionSpec(10, 346, 18, 2, 68, 2, 69),
        VersionSpec(11, 404, 20, 4, 81),
        VersionSpec(12, 466, 24, 2, 92, 2, 93)
    )

    private val ALIGNMENT_POSITIONS = mapOf(
        1 to intArrayOf(),
        2 to intArrayOf(6, 18),
        3 to intArrayOf(6, 22),
        4 to intArrayOf(6, 26),
        5 to intArrayOf(6, 30),
        6 to intArrayOf(6, 34),
        7 to intArrayOf(6, 22, 38),
        8 to intArrayOf(6, 24, 42),
        9 to intArrayOf(6, 26, 46),
        10 to intArrayOf(6, 28, 50),
        11 to intArrayOf(6, 30, 54),
        12 to intArrayOf(6, 32, 58)
    )

    fun encodeByteModeLevelL(text: String): Array<BooleanArray> {
        val rawBytes = text.toByteArray(Charsets.UTF_8)
        val spec = VERSION_SPECS_L.firstOrNull { candidate ->
            val countBits = if (candidate.version <= 9) 8 else 16
            val neededBits = 4 + countBits + rawBytes.size * 8
            neededBits <= candidate.dataCodewords * 8
        } ?: VERSION_SPECS_L.last()

        val maxPayload = spec.dataCodewords - if (spec.version <= 9) 2 else 3
        val payload = if (rawBytes.size > maxPayload) rawBytes.copyOf(maxPayload) else rawBytes

        val dataCodewords = buildDataCodewords(payload, spec)
        val interleaved = buildInterleavedCodewords(dataCodewords, spec)

        val size = spec.size
        val isFunction = Array(size) { BooleanArray(size) }
        val baseMatrix = Array(size) { BooleanArray(size) }

        drawFunctionPatterns(baseMatrix, isFunction, spec.version)
        placeDataBits(baseMatrix, isFunction, interleaved)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestMatrix = baseMatrix

        for (mask in 0..7) {
            val candidate = Array(size) { r -> baseMatrix[r].copyOf() }
            applyMask(candidate, isFunction, mask)
            drawFormatBits(candidate, mask) // Level L = 01
            if (spec.version >= 7) {
                drawVersionBits(candidate, spec.version)
            }
            val penalty = computePenalty(candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestMatrix = candidate
            }
        }
        return bestMatrix
    }

    private fun buildDataCodewords(payload: ByteArray, spec: VersionSpec): ByteArray {
        val bits = ArrayList<Int>(spec.dataCodewords * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Byte mode indicator: 0100
        appendBits(0b0100, 4)
        val countBits = if (spec.version <= 9) 8 else 16
        appendBits(payload.size, countBits)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }

        val capacityBits = spec.dataCodewords * 8
        val terminator = minOf(4, capacityBits - bits.size)
        repeat(terminator) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val out = ByteArray(spec.dataCodewords)
        val byteCount = bits.size / 8
        for (i in 0 until byteCount) {
            var v = 0
            for (b in 0 until 8) {
                v = (v shl 1) or bits[i * 8 + b]
            }
            out[i] = v.toByte()
        }

        var padToggle = true
        for (i in byteCount until spec.dataCodewords) {
            out[i] = (if (padToggle) 0xEC else 0x11).toByte()
            padToggle = !padToggle
        }
        return out
    }

    private fun buildInterleavedCodewords(data: ByteArray, spec: VersionSpec): ByteArray {
        val dataBlocks = ArrayList<ByteArray>()
        val ecBlocks = ArrayList<ByteArray>()
        val divisor = reedSolomonDivisor(spec.ecCodewordsPerBlock)

        var offset = 0
        repeat(spec.group1Blocks) {
            val block = data.copyOfRange(offset, offset + spec.group1DataCodewords)
            offset += spec.group1DataCodewords
            dataBlocks.add(block)
            ecBlocks.add(reedSolomonRemainder(block, divisor))
        }
        repeat(spec.group2Blocks) {
            val block = data.copyOfRange(offset, offset + spec.group2DataCodewords)
            offset += spec.group2DataCodewords
            dataBlocks.add(block)
            ecBlocks.add(reedSolomonRemainder(block, divisor))
        }

        val result = ByteArray(spec.totalCodewords)
        var pos = 0
        val maxDataLen = maxOf(spec.group1DataCodewords, spec.group2DataCodewords)
        for (i in 0 until maxDataLen) {
            for (block in dataBlocks) {
                if (i < block.size) result[pos++] = block[i]
            }
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (block in ecBlocks) {
                result[pos++] = block[i]
            }
        }
        return result
    }

    private fun gfMultiply(x: Int, y: Int): Int {
        var z = 0
        var a = x
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * a)
        }
        return z
    }

    private fun reedSolomonDivisor(degree: Int): ByteArray {
        val result = ByteArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = gfMultiply(result[j].toInt() and 0xFF, root).toByte()
                if (j + 1 < degree) {
                    result[j] = ((result[j].toInt() and 0xFF) xor (result[j + 1].toInt() and 0xFF)).toByte()
                }
            }
            root = gfMultiply(root, 0x02)
        }
        return result
    }

    private fun reedSolomonRemainder(data: ByteArray, divisor: ByteArray): ByteArray {
        val result = ByteArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor (result[0].toInt() and 0xFF)
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in divisor.indices) {
                result[i] = ((result[i].toInt() and 0xFF) xor gfMultiply(divisor[i].toInt() and 0xFF, factor)).toByte()
            }
        }
        return result
    }

    private fun drawFunctionPatterns(matrix: Array<BooleanArray>, isFunc: Array<BooleanArray>, version: Int) {
        val size = matrix.size
        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                matrix[r][c] = dark
                isFunc[r][c] = true
            }
        }

        // Timing patterns
        for (i in 0 until size) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Finder patterns + separators
        fun drawFinder(centerR: Int, centerC: Int) {
            for (dr in -4..4) {
                for (dc in -4..4) {
                    val dist = maxOf(abs(dr), abs(dc))
                    val dark = dist != 2 && dist != 4
                    setFunc(centerR + dr, centerC + dc, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(3, size - 4)
        drawFinder(size - 4, 3)

        // Alignment patterns
        val align = ALIGNMENT_POSITIONS[version] ?: intArrayOf()
        for (i in align.indices) {
            for (j in align.indices) {
                val isCorner = (i == 0 && j == 0) ||
                    (i == 0 && j == align.lastIndex) ||
                    (i == align.lastIndex && j == 0)
                if (!isCorner) {
                    val cr = align[i]
                    val cc = align[j]
                    for (dr in -2..2) {
                        for (dc in -2..2) {
                            setFunc(cr + dr, cc + dc, maxOf(abs(dr), abs(dc)) != 1)
                        }
                    }
                }
            }
        }

        // Reserve format info strips & dark module
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(8, size - 1 - i, false)
            setFunc(size - 1 - i, 8, false)
        }
        setFunc(size - 8, 8, true)

        // Reserve version info blocks for V7+
        if (version >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    setFunc(i, size - 11 + j, false)
                    setFunc(size - 11 + j, i, false)
                }
            }
        }
    }

    private fun placeDataBits(matrix: Array<BooleanArray>, isFunc: Array<BooleanArray>, codewords: ByteArray) {
        val size = matrix.size
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var col = size - 1
        var upward = true

        while (col >= 1) {
            if (col == 6) col--
            val rows = if (upward) (size - 1 downTo 0) else (0 until size)
            for (r in rows) {
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunc[r][c]) {
                        val dark = if (bitIdx < totalBits) {
                            ((codewords[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else false
                        matrix[r][c] = dark
                        bitIdx++
                    }
                }
            }
            col -= 2
            upward = !upward
        }
    }

    private fun applyMask(matrix: Array<BooleanArray>, isFunc: Array<BooleanArray>, mask: Int) {
        val size = matrix.size
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (!isFunc[r][c]) {
                    val invert = when (mask) {
                        0 -> (r + c) % 2 == 0
                        1 -> r % 2 == 0
                        2 -> c % 3 == 0
                        3 -> (r + c) % 3 == 0
                        4 -> ((r / 2) + (c / 3)) % 2 == 0
                        5 -> (r * c) % 2 + (r * c) % 3 == 0
                        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
                        7 -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
                        else -> false
                    }
                    if (invert) matrix[r][c] = !matrix[r][c]
                }
            }
        }
    }

    private fun drawFormatBits(matrix: Array<BooleanArray>, mask: Int) {
        // Error correction level L = 01
        val data = (0b01 shl 3) or mask
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412
        val size = matrix.size

        for (i in 0..5) matrix[8][i] = ((bits ushr (14 - i)) and 1) != 0
        matrix[8][7] = ((bits ushr 8) and 1) != 0
        matrix[8][8] = ((bits ushr 7) and 1) != 0
        matrix[7][8] = ((bits ushr 6) and 1) != 0
        for (i in 9..14) matrix[14 - i][8] = ((bits ushr (14 - i)) and 1) != 0

        for (i in 0..7) matrix[size - 1 - i][8] = ((bits ushr (14 - i)) and 1) != 0
        for (i in 8..14) matrix[8][size - 15 + i] = ((bits ushr (14 - i)) and 1) != 0
        matrix[size - 8][8] = true
    }

    private fun drawVersionBits(matrix: Array<BooleanArray>, version: Int) {
        var rem = version
        repeat(12) {
            rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        }
        val bits = (version shl 12) or rem
        val size = matrix.size
        for (i in 0 until 18) {
            val dark = ((bits ushr i) and 1) != 0
            val a = size - 11 + (i % 3)
            val b = i / 3
            matrix[a][b] = dark
            matrix[b][a] = dark
        }
    }

    private fun computePenalty(matrix: Array<BooleanArray>): Int {
        val size = matrix.size
        var penalty = 0

        // Rule 1: adjacent modules in row/col of same color
        for (r in 0 until size) {
            var runLen = 1
            for (c in 1 until size) {
                if (matrix[r][c] == matrix[r][c - 1]) {
                    runLen++
                    if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                } else runLen = 1
            }
        }
        for (c in 0 until size) {
            var runLen = 1
            for (r in 1 until size) {
                if (matrix[r][c] == matrix[r - 1][c]) {
                    runLen++
                    if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                } else runLen = 1
            }
        }

        // Rule 2: 2x2 blocks of same color
        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val color = matrix[r][c]
                if (color == matrix[r][c + 1] && color == matrix[r + 1][c] && color == matrix[r + 1][c + 1]) {
                    penalty += 3
                }
            }
        }
        return penalty
    }
}
