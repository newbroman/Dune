package uk.newbroman.dune

import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Places panorama frames by what is in them rather than by the motion sensor alone.
 *
 * Some phones' orientation sensors are well off in heading (the Doogee V31GT is 30°+ out in parts of a room:
 * the error follows which way the phone faces, as a compass bent by nearby metal would). Pitch and roll come
 * from gravity and are good to a few degrees. So: points matched between overlapping frames (found by
 * [PanoFeatures]) are checked pair by pair for a consistent turn (RANSAC), then every frame's orientation and
 * the lens width are solved together so the matched points line up (a robust least-squares fit). Heading is
 * left free; tilt is held loosely to gravity so the horizon stays level. Frames with nothing to match (a plain
 * ceiling) get the heading correction of the frames facing the same way.
 *
 * Pure Kotlin so it can be tested on a computer. Coordinates as in [Pano]: rotations are device → world,
 * row-major; device x right, y up, camera looks along -z; pixel (u, v) has v downwards.
 */
object PanoAlign {
    /** Matched points between frames [i] and [j]: pixel x,y pairs in images of [w]×[h]. */
    class Matches(val i: Int, val j: Int, val a: FloatArray, val b: FloatArray, val w: Int, val h: Int) {
        val n get() = a.size / 2
    }

    class Result(val rots: List<FloatArray>, val f: Double, val placed: Int, val log: String)

    private const val RANSAC_TRIES = 300
    private const val INLIER_DEG = 1.2
    private const val MIN_INLIERS = 12
    private const val MIN_RATIO = 0.25
    private const val TILT_W = 3.0      // how hard tilt is held to gravity (per degree, against ~0.5° match noise)
    private const val YAW_W = 0.01      // heading barely held: it's what the sensor gets wrong
    private const val LOSS_SCALE = 0.5  // degrees: residuals past this count less and less (soft L1)
    private val DEG = 180 / Math.PI

    /**
     * [rots0] the sensor's orientations, [ms] matched points, [fGuess] lens focal length / long side.
     * Returns null when too little matched to trust (the caller then keeps the sensor's placement).
     */
    fun solve(rots0: List<FloatArray>, ms: List<Matches>, fGuess: Double, minPlaced: Int = 3): Result? {
        val n = rots0.size
        if (n < 2) return null
        val r0 = rots0.map { r -> DoubleArray(9) { r[it].toDouble() } }
        // 1. keep pairs whose matches agree on one turn between the frames
        data class P(val i: Int, val j: Int, val a: Array<DoubleArray>, val b: Array<DoubleArray>, val pa: FloatArray, val pb: FloatArray, val w: Int, val h: Int)
        val rnd = java.util.Random(7)
        val kept = ArrayList<P>()
        for (m in ms) {
            if (m.n < MIN_INLIERS || m.i == m.j || m.i !in 0 until n || m.j !in 0 until n) continue
            val a = rays(m.a, m.w, m.h, fGuess); val b = rays(m.b, m.w, m.h, fGuess)
            val cosT = cos(Math.toRadians(INLIER_DEG))
            var best = BooleanArray(0); var bestN = 0
            val s = DoubleArray(9)
            repeat(RANSAC_TRIES) {
                val i1 = rnd.nextInt(m.n); var i2 = rnd.nextInt(m.n); var i3 = rnd.nextInt(m.n)
                if (i2 == i1) i2 = (i1 + 1) % m.n
                if (i3 == i1 || i3 == i2) i3 = (max(i1, i2) + 1) % m.n
                if (i3 == i1 || i3 == i2) return@repeat
                val q = kabsch(arrayOf(a[i1], a[i2], a[i3]), arrayOf(b[i1], b[i2], b[i3])) ?: return@repeat
                var cnt = 0
                val inl = BooleanArray(m.n) { k -> mulV(q, a[k], s); val ok = dot(s, b[k]) > cosT; if (ok) cnt++; ok }
                if (cnt > bestN) { bestN = cnt; best = inl }
            }
            if (bestN < MIN_INLIERS || bestN < MIN_RATIO * m.n) continue
            val idx = (0 until m.n).filter { best[it] }
            kept += P(m.i, m.j, Array(idx.size) { a[idx[it]] }, Array(idx.size) { b[idx[it]] },
                FloatArray(idx.size * 2) { m.a[idx[it / 2] * 2 + it % 2] }, FloatArray(idx.size * 2) { m.b[idx[it / 2] * 2 + it % 2] }, m.w, m.h)
        }
        // 2. frames joined (through matched pairs) to the first frame, which stays where the sensor put it
        val joined = BooleanArray(n); joined[0] = true
        var grew = true
        while (grew) { grew = false; for (p in kept) if (joined[p.i] != joined[p.j]) { joined[p.i] = true; joined[p.j] = true; grew = true } }
        val placed = joined.count { it }
        if (placed < max(2, minPlaced)) return null
        val pairs = kept.filter { joined[it.i] && joined[it.j] }
        val free = (1 until n).filter { joined[it] }
        val col = IntArray(n) { -1 }; free.forEachIndexed { k, fr -> col[fr] = 3 * k }
        val P = 3 * free.size + 1; val fCol = P - 1
        // 3. robust Levenberg–Marquardt over every placed frame's turn and the lens
        val R = r0.map { it.copyOf() }.toMutableList()
        var f = fGuess
        fun raysAt(p: P, fl: Double) = Pair(rays(p.pa, p.w, p.h, fl), rays(p.pb, p.w, p.h, fl))
        fun loss(r: Double) = 2 * (sqrt(1 + (r / LOSS_SCALE) * (r / LOSS_SCALE)) - 1)
        fun cost(Rs: List<DoubleArray>, fl: Double): Double {
            var c = 0.0
            val wa = DoubleArray(3); val wb = DoubleArray(3); val x = DoubleArray(3)
            for (p in pairs) {
                val (a, b) = raysAt(p, fl)
                for (k in a.indices) {
                    mulV(Rs[p.i], a[k], wa); mulV(Rs[p.j], b[k], wb); cross(wa, wb, x)
                    c += loss(x[0] * DEG) + loss(x[1] * DEG) + loss(x[2] * DEG)
                }
            }
            for (fr in free) { val v = logRot(mulT(Rs[fr], r0[fr])); c += loss(v[0] * DEG * TILT_W) + loss(v[1] * DEG * TILT_W) + loss(v[2] * DEG * YAW_W) }
            return c
        }
        fun err(Rs: List<DoubleArray>, fl: Double): DoubleArray {
            val e = ArrayList<Double>()
            val wa = DoubleArray(3); val wb = DoubleArray(3)
            for (p in pairs) {
                val (a, b) = raysAt(p, fl); val pe = DoubleArray(a.size)
                for (k in a.indices) { mulV(Rs[p.i], a[k], wa); mulV(Rs[p.j], b[k], wb); pe[k] = acos(dot(wa, wb).coerceIn(-1.0, 1.0)) * DEG }
                pe.sort(); e += pe[pe.size / 2]
            }
            e.sort(); return doubleArrayOf(e[e.size / 2], e[(e.size * 9 / 10).coerceAtMost(e.size - 1)])
        }
        val before = err(R, f)
        var lambda = 1e-3
        var cur = cost(R, f)
        val H = Array(P) { DoubleArray(P) }; val g = DoubleArray(P)
        val wa = DoubleArray(3); val wb = DoubleArray(3); val x = DoubleArray(3)
        val waE = DoubleArray(3); val wbE = DoubleArray(3); val xE = DoubleArray(3)
        val Ji = Array(3) { DoubleArray(3) }; val Jj = Array(3) { DoubleArray(3) }; val Jf = DoubleArray(3)
        val eps = 1e-5
        for (iter in 0 until 60) {
            for (row in H) row.fill(0.0); g.fill(0.0)
            for (p in pairs) {
                val (a, b) = raysAt(p, f); val (aE, bE) = raysAt(p, f + eps)
                val ci = col[p.i]; val cj = col[p.j]
                for (k in a.indices) {
                    mulV(R[p.i], a[k], wa); mulV(R[p.j], b[k], wb); cross(wa, wb, x)
                    mulV(R[p.i], aE[k], waE); mulV(R[p.j], bE[k], wbE); cross(waE, wbE, xE)
                    val d = dot(wa, wb)
                    for (r in 0..2) for (c in 0..2) {
                        Ji[r][c] = (wa[r] * wb[c] - if (r == c) d else 0.0) * DEG
                        Jj[r][c] = ((if (r == c) d else 0.0) - wb[r] * wa[c]) * DEG
                    }
                    for (r in 0..2) {
                        Jf[r] = (xE[r] - x[r]) / eps * DEG
                        val res = x[r] * DEG
                        val w = 1 / sqrt(1 + (res / LOSS_SCALE) * (res / LOSS_SCALE))
                        // accumulate wJᵀJ and wJᵀr over the (up to) seven non-zero columns of this row
                        val cols = IntArray(7); val vals = DoubleArray(7); var nc = 0
                        if (ci >= 0) for (c in 0..2) { cols[nc] = ci + c; vals[nc++] = Ji[r][c] }
                        if (cj >= 0) for (c in 0..2) { cols[nc] = cj + c; vals[nc++] = Jj[r][c] }
                        cols[nc] = fCol; vals[nc++] = Jf[r]
                        for (u in 0 until nc) {
                            g[cols[u]] += w * vals[u] * res
                            for (v in 0 until nc) H[cols[u]][cols[v]] += w * vals[u] * vals[v]
                        }
                    }
                }
            }
            for (fr in free) {
                val v = logRot(mulT(R[fr], r0[fr]))
                val wts = doubleArrayOf(TILT_W, TILT_W, YAW_W)
                for (c in 0..2) {
                    val res = v[c] * DEG * wts[c]; val jac = DEG * wts[c]
                    val w = 1 / sqrt(1 + (res / LOSS_SCALE) * (res / LOSS_SCALE))
                    g[col[fr] + c] += w * jac * res; H[col[fr] + c][col[fr] + c] += w * jac * jac
                }
            }
            var improved = false
            for (attempt in 0 until 8) {
                val A = Array(P) { r -> DoubleArray(P) { c -> H[r][c] + if (r == c) lambda * (H[r][r] + 1e-9) else 0.0 } }
                val step = solveSym(A, DoubleArray(P) { -g[it] }) ?: break
                val Rn = R.mapIndexed { fr, rr -> if (col[fr] >= 0) mul(expRot(step[col[fr]], step[col[fr] + 1], step[col[fr] + 2]), rr) else rr }
                val fn = (f + step[fCol]).coerceIn(0.45, 1.6)
                val c = cost(Rn, fn)
                if (c < cur) {
                    if (cur - c > 1e-7 * cur) improved = true
                    for (fr in 0 until n) R[fr] = Rn[fr]; f = fn; cur = c; lambda = max(lambda / 3, 1e-7)
                    break
                } else lambda *= 4
            }
            if (!improved) break
        }
        val after = err(R, f)
        // 4. frames with nothing matched: turn them like the placed frames that face the same way
        val heading = DoubleArray(n) { headingOf(r0[it]) }
        val corr = DoubleArray(n) { if (joined[it]) yawOf(mulT(R[it], r0[it])) else Double.NaN }
        val known = (0 until n).filter { joined[it] }
        var filled = 0
        for (fr in 0 until n) if (!joined[fr]) {
            // nearest placed frame on each side by heading, blended by closeness
            var lo = -1; var loD = 1e9; var hi = -1; var hiD = 1e9
            for (k in known) {
                val d = norm180(heading[k] - heading[fr])
                if (d <= 0 && -d < loD) { loD = -d; lo = k }
                if (d >= 0 && d < hiD) { hiD = d; hi = k }
            }
            val y = when {
                lo >= 0 && hi >= 0 && loD + hiD > 1e-6 -> {
                    val t = loD / (loD + hiD); val a = corr[lo]; val b = a + norm180(corr[hi] - a); a + t * (b - a)
                }
                lo >= 0 -> corr[lo]; hi >= 0 -> corr[hi]; else -> 0.0
            }
            R[fr] = mul(expRot(0.0, 0.0, Math.toRadians(y)), r0[fr]); filled++
        }
        val log = String.format(Locale.UK, "matched %d/%d frames (%d pairs, %d guessed) · lens %.3f · joins %.2f° → %.2f° (90%%: %.1f° → %.1f°)",
            placed, n, pairs.size, filled, f, before[0], after[0], before[1], after[1])
        return Result(R.map { r -> FloatArray(9) { r[it].toFloat() } }, f, placed, log)
    }

    // ---- geometry helpers --------------------------------------------------------------------------

    /** Unit rays in device coordinates for pixel x,y pairs. */
    fun rays(px: FloatArray, w: Int, h: Int, f: Double): Array<DoubleArray> {
        val F = f * max(w, h); val cx = (w - 1) / 2.0; val cy = (h - 1) / 2.0
        return Array(px.size / 2) { k ->
            val x = (px[2 * k] - cx) / F; val y = -(px[2 * k + 1] - cy) / F
            val l = sqrt(x * x + y * y + 1); doubleArrayOf(x / l, y / l, -1 / l)
        }
    }

    private fun headingOf(r: DoubleArray): Double {
        // where the camera looks, or (looking straight up/down) where the top of the phone points
        val fx = -r[2]; val fy = -r[5]; val fz = -r[8]
        return if (abs(fz) < 0.85) Math.toDegrees(atan2(fx, fy)) else Math.toDegrees(atan2(r[1], r[4]))
    }
    /** Turn about the vertical (degrees) of a small world-frame correction. */
    private fun yawOf(c: DoubleArray) = Math.toDegrees(atan2(c[3] - c[1], c[0] + c[4]))
    private fun norm180(d: Double): Double { var x = d % 360; if (x > 180) x -= 360; if (x < -180) x += 360; return x }

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun cross(a: DoubleArray, b: DoubleArray, o: DoubleArray) {
        o[0] = a[1] * b[2] - a[2] * b[1]; o[1] = a[2] * b[0] - a[0] * b[2]; o[2] = a[0] * b[1] - a[1] * b[0]
    }
    private fun mulV(r: DoubleArray, v: DoubleArray, o: DoubleArray) {
        o[0] = r[0] * v[0] + r[1] * v[1] + r[2] * v[2]; o[1] = r[3] * v[0] + r[4] * v[1] + r[5] * v[2]; o[2] = r[6] * v[0] + r[7] * v[1] + r[8] * v[2]
    }
    private fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> val r = i / 3; val c = i % 3; a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c] }
    /** a · bᵀ */
    private fun mulT(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> val r = i / 3; val c = i % 3; a[r * 3] * b[c * 3] + a[r * 3 + 1] * b[c * 3 + 1] + a[r * 3 + 2] * b[c * 3 + 2] }

    fun expRot(x: Double, y: Double, z: Double): DoubleArray {
        val t = sqrt(x * x + y * y + z * z)
        if (t < 1e-12) return doubleArrayOf(1.0, -z, y, z, 1.0, -x, -y, x, 1.0)
        val kx = x / t; val ky = y / t; val kz = z / t; val c = cos(t); val s = sin(t); val v = 1 - c
        return doubleArrayOf(
            c + kx * kx * v, kx * ky * v - kz * s, kx * kz * v + ky * s,
            ky * kx * v + kz * s, c + ky * ky * v, ky * kz * v - kx * s,
            kz * kx * v - ky * s, kz * ky * v + kx * s, c + kz * kz * v)
    }
    fun logRot(r: DoubleArray): DoubleArray {
        val ct = ((r[0] + r[4] + r[8] - 1) / 2).coerceIn(-1.0, 1.0); val t = acos(ct)
        val vx = r[7] - r[5]; val vy = r[2] - r[6]; val vz = r[3] - r[1]
        val s = sin(t)
        if (s < 1e-9) return doubleArrayOf(vx / 2, vy / 2, vz / 2)
        val k = t / (2 * s); return doubleArrayOf(vx * k, vy * k, vz * k)
    }

    /** Best rotation Q with b ≈ Q·a (Horn's quaternion method), row-major; null if degenerate. */
    fun kabsch(a: Array<DoubleArray>, b: Array<DoubleArray>): DoubleArray? {
        var sxx = 0.0; var sxy = 0.0; var sxz = 0.0; var syx = 0.0; var syy = 0.0; var syz = 0.0; var szx = 0.0; var szy = 0.0; var szz = 0.0
        for (k in a.indices) {
            val p = a[k]; val q = b[k]
            sxx += p[0] * q[0]; sxy += p[0] * q[1]; sxz += p[0] * q[2]
            syx += p[1] * q[0]; syy += p[1] * q[1]; syz += p[1] * q[2]
            szx += p[2] * q[0]; szy += p[2] * q[1]; szz += p[2] * q[2]
        }
        val N = arrayOf(
            doubleArrayOf(sxx + syy + szz, syz - szy, szx - sxz, sxy - syx),
            doubleArrayOf(syz - szy, sxx - syy - szz, sxy + syx, szx + sxz),
            doubleArrayOf(szx - sxz, sxy + syx, -sxx + syy - szz, syz + szy),
            doubleArrayOf(sxy - syx, szx + sxz, syz + szy, -sxx - syy + szz))
        val q = topEigen(N) ?: return null
        val w = q[0]; val x = q[1]; val y = q[2]; val z = q[3]
        return doubleArrayOf(
            w * w + x * x - y * y - z * z, 2 * (x * y - w * z), 2 * (x * z + w * y),
            2 * (x * y + w * z), w * w - x * x + y * y - z * z, 2 * (y * z - w * x),
            2 * (x * z - w * y), 2 * (y * z + w * x), w * w - x * x - y * y + z * z)
    }

    /** Eigenvector of the largest eigenvalue of a symmetric 4×4 (Jacobi rotations). */
    private fun topEigen(m: Array<DoubleArray>): DoubleArray? {
        val a = Array(4) { m[it].copyOf() }; val v = Array(4) { i -> DoubleArray(4) { if (it == i) 1.0 else 0.0 } }
        for (sweep in 0 until 30) {
            var off = 0.0
            for (p in 0 until 4) for (q in p + 1 until 4) off += a[p][q] * a[p][q]
            if (off < 1e-22) break
            for (p in 0 until 4) for (q in p + 1 until 4) {
                if (abs(a[p][q]) < 1e-300) continue
                val th = (a[q][q] - a[p][p]) / (2 * a[p][q])
                val t = (if (th >= 0) 1.0 else -1.0) / (abs(th) + sqrt(th * th + 1))
                val c = 1 / sqrt(t * t + 1); val s = t * c
                for (k in 0 until 4) { val akp = a[k][p]; val akq = a[k][q]; a[k][p] = c * akp - s * akq; a[k][q] = s * akp + c * akq }
                for (k in 0 until 4) { val apk = a[p][k]; val aqk = a[q][k]; a[p][k] = c * apk - s * aqk; a[q][k] = s * apk + c * aqk }
                for (k in 0 until 4) { val vkp = v[k][p]; val vkq = v[k][q]; v[k][p] = c * vkp - s * vkq; v[k][q] = s * vkp + c * vkq }
            }
        }
        var best = 0; for (i in 1 until 4) if (a[i][i] > a[best][best]) best = i
        val e = DoubleArray(4) { v[it][best] }
        val l = sqrt(e.sumOf { it * it }); if (l < 1e-12 || l.isNaN()) return null
        return DoubleArray(4) { e[it] / l }
    }

    /** Solves A x = b for symmetric positive-definite A (Cholesky); null if it isn't. */
    private fun solveSym(A: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size; val L = Array(n) { DoubleArray(n) }
        for (i in 0 until n) for (j in 0..i) {
            var s = A[i][j]; for (k in 0 until j) s -= L[i][k] * L[j][k]
            if (i == j) { if (s <= 0) return null; L[i][i] = sqrt(s) } else L[i][j] = s / L[j][j]
        }
        val y = DoubleArray(n); for (i in 0 until n) { var s = b[i]; for (k in 0 until i) s -= L[i][k] * y[k]; y[i] = s / L[i][i] }
        val x = DoubleArray(n); for (i in n - 1 downTo 0) { var s = y[i]; for (k in i + 1 until n) s -= L[k][i] * x[k]; x[i] = s / L[i][i] }
        return x
    }
}
