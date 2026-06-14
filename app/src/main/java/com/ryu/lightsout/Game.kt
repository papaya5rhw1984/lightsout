package com.ryu.lightsout

import kotlin.random.Random

/**
 * Pure-Kotlin Lights Out game engine.
 * Faithful port of the source HTML logic:
 *  - flip(): toggles a cell and its orthogonal neighbours.
 *  - genWith(): generate solvable puzzle by random flips.
 *  - solvePresses(): GF(2) Gaussian-elimination solver (for hints / optimal next move).
 *  - daily mode: deterministic puzzle seeded by date (mulberry32 + FNV-1a hash).
 */

enum class Mode { FREE, DAILY }

/** Result of pressing or generating, returned for the UI to react. */
class Board(var n: Int) {
    var grid: BooleanArray = BooleanArray(n * n)

    fun idx(r: Int, c: Int) = r * n + c

    fun flip(r: Int, c: Int) {
        val deltas = arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        for (d in deltas) {
            val rr = r + d[0]
            val cc = c + d[1]
            if (rr in 0 until n && cc in 0 until n) {
                val i = idx(rr, cc)
                grid[i] = !grid[i]
            }
        }
    }

    fun remaining(): Int = grid.count { it }

    fun allOff(): Boolean = grid.none { it }

    /** Generate a solvable puzzle using the given RNG (returns double in [0,1)) and shuffle count. */
    fun genWith(rnd: () -> Double, shuffles: Int) {
        grid = BooleanArray(n * n)
        val used = HashSet<Int>()
        var i = 0
        while (i < shuffles) {
            val p = (rnd() * n * n).toInt().coerceIn(0, n * n - 1)
            if (used.contains(p)) {
                // mirror JS (i-- then for-loop's i++ => net no progress); retry without advancing.
                if (used.size >= n * n) break // guard against infinite loop when board is full
                continue
            }
            used.add(p)
            flip(p / n, p % n)
            i++
        }
        if (grid.none { it }) flip(0, 0)
    }

    /**
     * GF(2) solver. Returns list of cell indices to press to clear the board
     * (one particular solution from Gaussian elimination). Empty if already solved.
     */
    fun solvePresses(): List<Int> {
        val sz = n * n
        // A[row][col]; b[row]
        val a = Array(sz) { IntArray(sz) }
        val b = IntArray(sz)
        for (i in 0 until sz) b[i] = if (grid[i]) 1 else 0
        // Build coefficient matrix: pressing cell j affects cell (rr*n+cc).
        val deltas = arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        for (j in 0 until sz) {
            val r = j / n
            val c = j % n
            for (d in deltas) {
                val rr = r + d[0]
                val cc = c + d[1]
                if (rr in 0 until n && cc in 0 until n) a[rr * n + cc][j] = 1
            }
        }
        var row = 0
        val where = IntArray(sz) { -1 }
        var col = 0
        while (col < sz && row < sz) {
            var sel = -1
            for (i in row until sz) {
                if (a[i][col] != 0) {
                    sel = i
                    break
                }
            }
            if (sel < 0) {
                col++
                continue
            }
            val tmp = a[sel]; a[sel] = a[row]; a[row] = tmp
            val tb = b[sel]; b[sel] = b[row]; b[row] = tb
            for (i in 0 until sz) {
                if (i != row && a[i][col] != 0) {
                    for (k in col until sz) a[i][k] = a[i][k] xor a[row][k]
                    b[i] = b[i] xor b[row]
                }
            }
            where[col] = row
            row++
            col++
        }
        val x = IntArray(sz)
        for (c2 in 0 until sz) if (where[c2] >= 0) x[c2] = b[where[c2]]
        val presses = ArrayList<Int>()
        for (i in 0 until sz) if (x[i] != 0) presses.add(i)
        return presses
    }
}

/** FNV-1a 32-bit string hash (matches JS hashStr). */
fun hashStr(s: String): Long {
    var h = 2166136261L and 0xFFFFFFFFL
    for (ch in s) {
        h = h xor (ch.code.toLong() and 0xFFFFFFFFL)
        h = (h * 16777619L) and 0xFFFFFFFFL
    }
    return h and 0xFFFFFFFFL
}

/** mulberry32 PRNG (matches JS), returns generator producing doubles in [0,1). */
fun mulberry32(seed: Long): () -> Double {
    var a = (seed and 0xFFFFFFFFL).toInt()
    return {
        a = (a + 0x6D2B79F5)
        var t = a
        t = t xor (t ushr 15)
        t = mul32(t, 1 or a)
        val t2 = t + mul32(t xor (t ushr 7), 61 or t)
        t = t2 xor t
        ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }
}

private fun mul32(x: Int, y: Int): Int {
    // Emulate Math.imul: 32-bit signed multiply.
    return x * y
}

/** java.util.Random wrapper producing doubles, for free mode. */
fun systemRng(): () -> Double {
    val r = Random.Default
    return { r.nextDouble() }
}
