package uk.newbroman.dune

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Panoramas made from the phone's motion sensors: Dune shows where to point, takes a frame each time the
 * phone is held still on a target, and lays every frame onto a sphere using the orientation it was taken at.
 * "360" covers the whole sphere (sky and ground) and is saved as an equirectangular photo sphere; "Pano" is
 * a sweep around the horizon. Both carry Google's panorama metadata, so Google Photos opens them in its
 * 360 / panorama viewer.
 *
 * The sensor only gives a first guess: frames are then lined up by matching points in their overlaps
 * ([PanoFeatures], [PanoAlign]). Turn the phone around the lens rather than around yourself: things close by
 * can still show small steps at the joins; distant scenes join cleanly.
 *
 * Coordinates: world is east/north/up (Android's rotation vector); device is x right, y up, z out of the
 * screen, natural (portrait) orientation; the camera looks along -z.
 */
object Pano {
    /** A place to point the camera: [yaw] degrees right of where you started, [pitch] degrees up. */
    data class Target(val yaw: Double, val pitch: Double)

    /** One frame on disk with the device → world rotation it was taken at. */
    class Shot(val file: File, val r: FloatArray)

    /**
     * Lens: focal length as a fraction of the image's long side (portrait height), so the same number works
     * for any frame size. From the camera's own focal length and sensor size; [fallbackVfov] if unknown.
     */
    fun focalOfLong(focalMm: Float?, sensorLongMm: Float?, fallbackVfov: Double = 66.0): Double =
        if (focalMm != null && sensorLongMm != null && focalMm > 0 && sensorLongMm > 0) (focalMm / sensorLongMm).toDouble()
        else 0.5 / Math.tan(Math.toRadians(fallbackVfov / 2))

    /** Field of view (degrees) across a side of [px] pixels, for focal length [f] in pixels. */
    fun fov(px: Double, f: Double) = Math.toDegrees(2 * atan(px / 2 / f))

    /** Where to take the frames. Overlap of about a quarter between neighbours. */
    fun targets(sphere: Boolean, hfov: Double, vfov: Double): List<Target> {
        val step = hfov * 0.72
        fun ring(pitch: Double, n: Int) = (0 until n).map { Target(it * 360.0 / n, pitch) }
        if (!sphere) return ring(0.0, ceil(360 / step).toInt())
        val n0 = ceil(360 / step).toInt()
        val up = min(vfov * 0.75, 55.0)
        // the frame's corners shrink towards the pole, so count the top ring at its lower edge's latitude
        val nUp = max(4, ceil(360 / (step / cos(Math.toRadians(up - vfov / 2 + 4)))).toInt())
        val ringUp = ring(up, nUp).map { it.copy(yaw = it.yaw + 180.0 / nUp) }
        val ringDown = ring(-up, nUp).map { it.copy(yaw = it.yaw + 180.0 / nUp) }
        val poles = if (up + vfov / 2 >= 88) emptyList() else listOf(Target(0.0, 90.0), Target(0.0, -90.0))
        return ring(0.0, n0) + ringUp + poles.take(1) + ringDown + poles.drop(1)
    }

    /** Unit vector in the world for an azimuth (degrees clockwise from north) and elevation (degrees). */
    fun dir(azDeg: Double, elDeg: Double): DoubleArray {
        val a = Math.toRadians(azDeg); val e = Math.toRadians(elDeg)
        return doubleArrayOf(cos(e) * sin(a), cos(e) * cos(a), sin(e))
    }
    /** Where the camera points, in the world: R · (0, 0, -1). */
    fun forward(r: FloatArray) = doubleArrayOf(-r[2].toDouble(), -r[5].toDouble(), -r[8].toDouble())
    fun azimuth(v: DoubleArray) = Math.toDegrees(atan2(v[0], v[1]))
    fun elevation(v: DoubleArray) = Math.toDegrees(asin(v[2].coerceIn(-1.0, 1.0)))
    fun angle(a: DoubleArray, b: DoubleArray) = Math.toDegrees(acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)))
    /** A world direction in device coordinates: Rᵀ · w. */
    fun toDevice(r: FloatArray, w: DoubleArray) = doubleArrayOf(
        r[0] * w[0] + r[3] * w[1] + r[6] * w[2],
        r[1] * w[0] + r[4] * w[1] + r[7] * w[2],
        r[2] * w[0] + r[5] * w[1] + r[8] * w[2])

    /**
     * Lays the frames onto an equirectangular canvas and saves it to Pictures/Dune with panorama metadata.
     * [startAz] is the azimuth of the first frame (it becomes the middle of the picture), [fLong] the focal
     * length as a fraction of a frame's long side.
     */
    suspend fun stitch(ctx: Context, shots: List<Shot>, sphere: Boolean, startAz: Double, fLong: Double,
                       progress: (Float) -> Unit = {}): Uri? = withContext(Dispatchers.Default) {
        if (shots.isEmpty()) return@withContext null
        val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(shots[0].file.path, probe)
        val fw = probe.outWidth; val fh = probe.outHeight
        if (fw <= 0 || fh <= 0) return@withContext null
        // Phones don't always report their lens width correctly: measure it from how the frames overlap.
        val small = shots.map { sh ->
            BitmapFactory.decodeFile(sh.file.path, BitmapFactory.Options().apply { inSampleSize = max(1, max(fw, fh) / 256) })?.let { bm ->
                val g = gray(bm); bm.recycle(); g
            }
        }
        val g0 = small.firstOrNull { it != null }
        val gs = small.map { it?.second }
        val sw = g0?.first?.first ?: 0; val sh = g0?.first?.second ?: 0
        var rots = shots.map { it.r }
        // Place frames by what's in them: match points between overlapping frames and solve every frame's
        // turn and the lens together. Some phones' sensors are 30°+ out in heading, which no nudging fixes.
        val aligned = if (PanoFeatures.available()) runCatching {
            val ms = PanoFeatures.match(shots.map { it.file }, rots) { progress(it) }
            PanoAlign.solve(rots, ms, fLong, minPlaced = max(3, (shots.size * 0.4).toInt()))
        }.getOrNull() else null
        val f0: Double
        if (aligned != null) {
            rots = aligned.rots; f0 = aligned.f; lastRefine = aligned.log
        } else {
            // too little matched (or no OpenCV): the sensor's placement, nudged a little, lens from overlap
            f0 = if (g0 != null) calibrate(rots, gs, sw, sh, fLong) else fLong
            if (g0 != null) rots = refine(rots, gs, sw, sh, f0)
            lastRefine = (if (PanoFeatures.available()) "too little matched · " else "no matcher · ") + lastRefine
        }
        lastFocal = f0
        // and even out the brightness between frames
        val gain = if (g0 != null) gains(rots, gs, sw, sh, f0) else null
        lastLog = String.format(Locale.UK, "%d frames %d×%d · lens %.3f (phone said %.3f) · match %.2f · %s · gains %s",
            shots.size, fw, fh, f0, fLong, lastScore, lastRefine, gain?.joinToString(" ") { String.format(Locale.UK, "%.2f", it) } ?: "-")
        keepLast(ctx, shots, sphere, startAz, fLong)
        val c = compose(rots, fw, fh, sphere, startAz, f0, { p -> progress(if (aligned != null) 0.6f + 0.4f * p else p) }, gain) { n ->
            BitmapFactory.decodeFile(shots[n].file.path)?.let { bm ->
                if (bm.width != fw || bm.height != fh) { bm.recycle(); null }
                else IntArray(fw * fh).also { bm.getPixels(it, 0, fw, 0, 0, fw, fh); bm.recycle() }
            }
        }
        val bmp = Bitmap.createBitmap(c.px, c.w, c.h, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray(); bmp.recycle()
        save(ctx, bytes, xmp(c.w, c.h, c.fullW, c.fullW / 2, c.left, c.top), sphere)
    }

    /** What the last stitch measured, for the log and for sharing. */
    @Volatile var lastLog = ""

    private fun lastDir(ctx: Context) = File(ctx.filesDir, "pano-last")

    /** Keeps the frames of the latest panorama (replacing the one before) so it can be stitched again or shared. */
    private fun keepLast(ctx: Context, shots: List<Shot>, sphere: Boolean, startAz: Double, fLong: Double) = runCatching {
        val d = lastDir(ctx); val tmp = File(ctx.filesDir, "pano-last.new")
        tmp.deleteRecursively(); tmp.mkdirs()
        val meta = org.json.JSONObject().put("sphere", sphere).put("startAz", startAz).put("fLong", fLong)
            .put("model", Build.MANUFACTURER + " " + Build.MODEL).put("log", lastLog)
        val arr = org.json.JSONArray()
        shots.forEachIndexed { i, sh ->
            val name = "f%02d.jpg".format(i)
            sh.file.copyTo(File(tmp, name), overwrite = true)
            arr.put(org.json.JSONObject().put("file", name).put("r", org.json.JSONArray(sh.r.map { it.toDouble() })))
        }
        File(tmp, "meta.json").writeText(meta.put("frames", arr).toString(1))
        d.deleteRecursively(); tmp.renameTo(d)
    }

    fun hasLast(ctx: Context) = File(lastDir(ctx), "meta.json").exists()

    /** Stitches the kept frames again (after an update to the stitcher, say). */
    suspend fun restitch(ctx: Context, progress: (Float) -> Unit = {}): Uri? {
        val d = lastDir(ctx)
        val m = org.json.JSONObject(File(d, "meta.json").readText())
        val fr = m.getJSONArray("frames")
        // copy out first: stitching keeps its frames again, replacing this folder
        val work = File(ctx.cacheDir, "pano-restitch").apply { deleteRecursively(); mkdirs() }
        val shots = (0 until fr.length()).map { i ->
            val o = fr.getJSONObject(i); val r = o.getJSONArray("r")
            val f = File(work, o.getString("file")); File(d, o.getString("file")).copyTo(f, overwrite = true)
            Shot(f, FloatArray(9) { r.getDouble(it).toFloat() })
        }
        return stitch(ctx, shots, m.getBoolean("sphere"), m.getDouble("startAz"), m.getDouble("fLong"), progress)
            .also { work.deleteRecursively() }
    }

    /** The kept frames and their orientations as one zip in Downloads/Dune, to send for a look. */
    fun shareLast(ctx: Context): Uri? = runCatching {
        val d = lastDir(ctx)
        val name = "Dune-pano-frames-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".zip"
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Dune")
        }
        val u = ctx.contentResolver.insert(if (Build.VERSION.SDK_INT >= 29) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Files.getContentUri("external"), v) ?: return null
        ctx.contentResolver.openOutputStream(u)?.use { os ->
            java.util.zip.ZipOutputStream(os).use { z ->
                d.listFiles()?.sortedBy { it.name }?.forEach { f -> z.putNextEntry(java.util.zip.ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
            }
        }
        u
    }.getOrNull()

    /** The lens width the last stitch measured (focal length ÷ long side), to aim the next panorama's targets with. */
    @Volatile var lastFocal: Double? = null

    private fun gray(bm: Bitmap): Pair<Pair<Int, Int>, FloatArray> {
        val w = bm.width; val h = bm.height; val px = IntArray(w * h); bm.getPixels(px, 0, w, 0, 0, w, h)
        return (w to h) to FloatArray(w * h) { val c = px[it]; ((c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f) }
    }

    /**
     * Finds the focal length (as a fraction of a frame's long side) that makes overlapping frames agree best: points of
     * one frame are carried through both frames' orientations into the other, and the brightness differences summed.
     * [g] are small greyscale frames (w × h); returns [guess] if there's too little overlap to judge.
     */
    fun calibrate(rots: List<FloatArray>, g: List<FloatArray?>, w: Int, h: Int, guess: Double): Double {
        val near = neighbours(rots, g)
        if (near.isEmpty()) return guess
        // How well the frames agree at a lens width: the correlation of their overlapping parts (immune to one frame
        // being brighter than the next), using only places with detail – blown-out sky and flat ground agree at any
        // width, which pulled the old (brightness-difference) measure towards widths with little but sky in common.
        fun score(fl: Double): Double {
            var tot = 0.0; var wsum = 0.0
            for ((i, j) in near) {
                val (r, n) = pairCorr(rots[i], rots[j], g[i]!!, g[j]!!, w, h, fl)
                if (n >= 120) { tot += r * n; wsum += n.toDouble() }
            }
            return if (wsum < 400) -1.0 else tot / wsum
        }
        var best = guess; var bestS = score(guess)
        var s = 0.45
        while (s <= 2.2) { val fl = guess * s; val v = score(fl); if (v > bestS) { bestS = v; best = fl }; s *= 1.03 }
        var t = 0.97
        while (t <= 1.03) { val fl = best * t; val v = score(fl); if (v > bestS) { bestS = v; best = fl }; t += 0.004 }
        lastScore = bestS
        // a poor match anywhere means the frames can't tell us: keep what the phone says
        return if (bestS < 0.35) guess else best
    }

    /** How well the best lens width lined the frames up (correlation, 1 = perfectly), for the log. */
    @Volatile var lastScore = 0.0

    /**
     * Small turns to each frame (about the world's axes, coarse then fine) that make its overlaps with its
     * neighbours agree best. Returns the corrected orientations; frame 0 is the fixed reference.
     */
    fun refine(rots: List<FloatArray>, g: List<FloatArray?>, w: Int, h: Int, fl: Double): List<FloatArray> {
        val r = rots.map { it.copyOf() }.toMutableList()
        val near = neighbours(rots, g)
        if (near.isEmpty()) return r
        val adj = rots.indices.map { k -> near.filter { it.first == k || it.second == k } }
        fun score(k: Int, rk: FloatArray): Double {
            var t = 0.0; var n = 0
            for ((i, j) in adj[k]) {
                val (c, m) = if (i == k) pairCorr(rk, r[j], g[i]!!, g[j]!!, w, h, fl) else pairCorr(r[i], rk, g[i]!!, g[j]!!, w, h, fl)
                if (m >= 60) { t += c * m; n += m }
            }
            return if (n == 0) -2.0 else t / n
        }
        // frames nearest the fixed first one first, so its placement spreads outwards
        val fwd0 = forward(rots[0])
        val order = r.indices.filter { it != 0 && g[it] != null && adj[it].isNotEmpty() }.sortedBy { angle(forward(rots[it]), fwd0) }
        for (step in doubleArrayOf(1.0, 0.5, 0.25, 0.12, 0.06)) repeat(3) {
            for (k in order) {
                var best = score(k, r[k])
                var moved = true; var tries = 0
                while (moved && tries++ < 8) {
                    moved = false
                    for (axis in 0..2) for (sgn in intArrayOf(1, -1)) {
                        val cand = mul(turn(axis, sgn * step), r[k])
                        // the sensor is off by a degree or two at most: never move a frame further than that
                        if (offBy(cand, rots[k]) > MAX_NUDGE) continue
                        val v = score(k, cand)
                        if (v > best + 1e-5) { best = v; r[k] = cand; moved = true }
                    }
                }
            }
        }
        // keep the result only if the joins agree better overall than the sensor's placing
        fun total(rs: List<FloatArray>): Double {
            var t = 0.0; var n = 0
            for ((i, j) in near) { val (c, m) = pairCorr(rs[i], rs[j], g[i]!!, g[j]!!, w, h, fl); if (m >= 60) { t += c * m; n += m } }
            return if (n == 0) -2.0 else t / n
        }
        val before = total(rots); val after = total(r)
        lastRefine = String.format(java.util.Locale.UK, "joins %.3f → %.3f", before, after)
        return if (after > before + 0.005) r else rots
    }

    @Volatile var lastRefine = ""
    private const val MAX_NUDGE = 3.0

    /** How far apart two orientations are, in degrees. */
    private fun offBy(a: FloatArray, b: FloatArray): Double {
        // trace of a · bᵀ = 1 + 2 cos θ
        var tr = 0.0
        for (i in 0..2) for (k in 0..2) tr += a[i * 3 + k] * b[i * 3 + k]
        return Math.toDegrees(acos(((tr - 1) / 2).coerceIn(-1.0, 1.0)))
    }

    /** A turn of [deg] degrees about world axis 0 (east), 1 (north) or 2 (up), row-major. */
    private fun turn(axis: Int, deg: Double): FloatArray {
        val a = Math.toRadians(deg); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        return when (axis) {
            0 -> floatArrayOf(1f, 0f, 0f, 0f, c, -s, 0f, s, c)
            1 -> floatArrayOf(c, 0f, s, 0f, 1f, 0f, -s, 0f, c)
            else -> floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f)
        }
    }
    private fun mul(a: FloatArray, b: FloatArray) = FloatArray(9) { i -> val r = i / 3; val c = i % 3; a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c] }

    /** Pairs of frames that should overlap: the closest ones, not too close to say anything. */
    private fun neighbours(rots: List<FloatArray>, g: List<FloatArray?>): List<Pair<Int, Int>> {
        val fwd = rots.map { forward(it) }
        val pairs = ArrayList<Pair<Int, Int>>()
        for (i in rots.indices) for (j in i + 1 until rots.size) if (g[i] != null && g[j] != null) pairs += i to j
        return pairs.filter { (i, j) -> angle(fwd[i], fwd[j]) in 5.0..60.0 }.sortedBy { (i, j) -> angle(fwd[i], fwd[j]) }.take(24)
    }

    /** Walks frame a's detailed pixels into frame b at lens width [fl]; calls [each] with both brightnesses. */
    private inline fun overlap(ra: FloatArray, rb: FloatArray, a: FloatArray, b: FloatArray, w: Int, h: Int, fl: Double,
                               each: (Float, Float) -> Unit) {
        val f = fl * max(w, h); val cx = (w - 1) / 2.0; val cy = (h - 1) / 2.0
        var y = 3
        while (y < h - 3) {
            var x = 3
            while (x < w - 3) {
                val k0 = y * w + x
                val av = a[k0]
                // detail here (and not blown out): skip flat sky, flat shadow and the sun
                val gx = a[k0 + 1] - a[k0 - 1]; val gy = a[k0 + w] - a[k0 - w]
                if (av < 245f && av > 8f && gx * gx + gy * gy > 36f) {
                    val dx = (x - cx) / f; val dy = -(y - cy) / f; val dz = -1.0
                    val wx = ra[0] * dx + ra[1] * dy + ra[2] * dz; val wy = ra[3] * dx + ra[4] * dy + ra[5] * dz; val wz = ra[6] * dx + ra[7] * dy + ra[8] * dz
                    val ex = rb[0] * wx + rb[3] * wy + rb[6] * wz; val ey = rb[1] * wx + rb[4] * wy + rb[7] * wz; val ez = rb[2] * wx + rb[5] * wy + rb[8] * wz
                    if (ez < -0.1) {
                        val u = cx + f * ex / -ez; val v = cy - f * ey / -ez
                        if (u >= 1 && v >= 1 && u < w - 2 && v < h - 2) {
                            val ui = u.toInt(); val vi = v.toInt(); val fu = (u - ui).toFloat(); val fv = (v - vi).toFloat()
                            val k = vi * w + ui
                            each(av, (b[k] * (1 - fu) + b[k + 1] * fu) * (1 - fv) + (b[k + w] * (1 - fu) + b[k + w + 1] * fu) * fv)
                        }
                    }
                }
                x += 2
            }
            y += 2
        }
    }

    /** Correlation of the overlap of two frames at a lens width, and how many points it rests on. */
    private fun pairCorr(ra: FloatArray, rb: FloatArray, a: FloatArray, b: FloatArray, w: Int, h: Int, fl: Double): Pair<Double, Int> {
        var n = 0; var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
        overlap(ra, rb, a, b, w, h, fl) { x, y -> n++; sa += x; sb += y; saa += x * x; sbb += y * y; sab += x * y }
        if (n < 30) return 0.0 to 0
        val va = saa - sa * sa / n; val vb = sbb - sb * sb / n
        if (va <= 1e-6 || vb <= 1e-6) return 0.0 to 0
        return (sab - sa * sb / n) / sqrt(va * vb) to n
    }

    /**
     * Brightness per frame so neighbours match where they overlap (exposure changes as you turn towards the sun):
     * least squares on the log of the overlap means, gently held to 1. Returns a multiplier per frame.
     */
    fun gains(rots: List<FloatArray>, g: List<FloatArray?>, w: Int, h: Int, fl: Double): DoubleArray {
        val n = rots.size
        val eq = ArrayList<Triple<Int, Int, Double>>()   // i, j, log(mean_i / mean_j) over their overlap
        for ((i, j) in neighbours(rots, g)) {
            var c = 0; var si = 0.0; var sj = 0.0
            overlap(rots[i], rots[j], g[i]!!, g[j]!!, w, h, fl) { x, y -> if (y < 245f && y > 8f) { c++; si += x; sj += y } }
            if (c >= 80 && si > 0 && sj > 0) eq += Triple(i, j, ln(si / sj))
        }
        val lg = DoubleArray(n)
        repeat(60) {
            for (k in 0 until n) {
                // gain_k · mean_k should equal gain_m · mean_m:  lg_k − lg_m = −d (k first) or +d (k second)
                var num = 0.0; var den = 0.1   // the 0.1 pulls towards no change
                for ((i, j, d) in eq) {
                    if (i == k) { num += lg[j] - d; den += 1 } else if (j == k) { num += lg[i] + d; den += 1 }
                }
                lg[k] = num / den
            }
        }
        return DoubleArray(n) { exp(lg[it]).coerceIn(0.4, 2.5) }
    }

    /** The finished picture and where it sits within the full 360 × 180 sphere. */
    class Canvas(val px: IntArray, val w: Int, val h: Int, val fullW: Int, val left: Int, val top: Int)

    /** The stitching itself, without Android: frame [n] comes from [load] as ARGB pixels, fw × fh. */
    fun compose(rots: List<FloatArray>, fw: Int, fh: Int, sphere: Boolean, startAz: Double, fLong: Double,
                progress: (Float) -> Unit = {}, gain: DoubleArray? = null, load: (Int) -> IntArray?): Canvas {
        val f = fLong * max(fw, fh)
        val hfov = fov(fw.toDouble(), f); val vfov = fov(fh.toDouble(), f)
        val rad = Math.toDegrees(atan(sqrt((fw * fw + fh * fh).toDouble()) / 2 / f))   // centre-to-corner angle

        // The canvas: the whole sphere, or the band and span the sweep covered.
        val centres = rots.map { forward(it) }
        val yaws = centres.map { norm180(azimuth(it) - startAz) }
        val els = centres.map { elevation(it) }
        val ppd: Double; val lonL: Double; val lonSpan: Double; val latT: Double; val latSpan: Double
        if (sphere) {
            lonL = -180.0; lonSpan = 360.0; latT = 90.0; latSpan = 180.0
            ppd = min(f * PI / 180, 5120.0 / 360)
        } else {
            val sorted = yaws.sorted()
            // the largest gap between neighbouring frames is where the sweep isn't: the picture starts after it
            var gapAt = sorted.size - 1; var gap = sorted[0] + 360 - sorted.last()
            for (i in 0 until sorted.size - 1) if (sorted[i + 1] - sorted[i] > gap) { gap = sorted[i + 1] - sorted[i]; gapAt = i }
            val full = gap < hfov * 0.9
            if (full) { lonL = -180.0; lonSpan = 360.0 }
            else {
                val first = sorted[(gapAt + 1) % sorted.size]
                lonL = first - hfov / 2; lonSpan = min(360.0, 360 - gap + hfov)
            }
            latT = min(90.0, els.max() + vfov / 2); latSpan = latT - max(-90.0, els.min() - vfov / 2)
            ppd = min(f * PI / 180, 9000.0 / lonSpan)
        }
        val fullW = (360 * ppd).roundToInt()
        val W = if (lonSpan >= 360) fullW else (lonSpan * ppd).roundToInt()
        val H = (latSpan * ppd).roundToInt()
        val out = IntArray(W * H)
        val best = FloatArray(W * H)     // how central the chosen frame's sample was (0 = nothing yet)
        // per-column azimuth and per-row elevation, worked out once
        val sinAz = DoubleArray(W); val cosAz = DoubleArray(W)
        for (i in 0 until W) { val a = Math.toRadians(startAz + lonL + (i + .5) / ppd); sinAz[i] = sin(a); cosAz[i] = cos(a) }
        val sinEl = DoubleArray(H); val cosEl = DoubleArray(H)
        for (j in 0 until H) { val e = Math.toRadians(latT - (j + .5) / ppd); sinEl[j] = sin(e); cosEl[j] = cos(e) }
        val band = 0.025f    // weights this close blend, so joins are soft rather than hard edges
        val cx = (fw - 1) / 2.0; val cy = (fh - 1) / 2.0

        rots.forEachIndexed { n, r ->
            progress(n.toFloat() / rots.size)
            val px = load(n) ?: return@forEachIndexed
            gain?.getOrNull(n)?.takeIf { abs(it - 1) > 0.02 }?.let { k -> brighten(px, k) }
            val el = els[n]; val yaw = yaws[n]
            // rows and columns this frame can reach
            val j0 = max(0, floor((latT - (el + rad)) * ppd).toInt()); val j1 = min(H - 1, ceil((latT - (el - rad)) * ppd).toInt())
            val nearPole = abs(el) + rad >= 84
            val half = if (nearPole) 180.0 else min(180.0, Math.toDegrees(asin(min(1.0, sin(Math.toRadians(rad)) / cos(Math.toRadians(abs(el) + rad * .5))))) * 1.2 + 2)
            val iA = floor((yaw - half - lonL) * ppd).toInt(); val iB = ceil((yaw + half - lonL) * ppd).toInt()
            val cols = if (half >= 180 || iB - iA >= fullW) (0 until W).toList().toIntArray()
                       else (iA..iB).map { if (lonSpan >= 360) Math.floorMod(it, W) else it }.filter { it in 0 until W }.distinct().toIntArray()
            for (j in j0..j1) {
                val se = sinEl[j]; val ce = cosEl[j]; val row = j * W
                for (i in cols) {
                    val wx = ce * sinAz[i]; val wy = ce * cosAz[i]; val wz = se
                    val dz = r[2] * wx + r[5] * wy + r[8] * wz
                    if (dz >= -0.05) continue
                    val dx = r[0] * wx + r[3] * wy + r[6] * wz
                    val dy = r[1] * wx + r[4] * wy + r[7] * wz
                    val u = cx + f * dx / -dz; val v = cy - f * dy / -dz
                    if (u < 0 || v < 0 || u > fw - 1 || v > fh - 1) continue
                    // a little less weight towards the frame's edges, where lenses are softest
                    val edge = min(min(u, fw - 1 - u) / fw, min(v, fh - 1 - v) / fh).toFloat()
                    val w = (-dz).toFloat() * 0.5f + min(edge, 0.25f) * 2f
                    val k = row + i; val b = best[k]
                    if (w <= b - band) continue
                    val c = bilinear(px, fw, fh, u, v)
                    if (b == 0f || w >= b + band) { out[k] = c; best[k] = w }
                    else { out[k] = mix(out[k], c, ((w - b + band) / (2 * band)).coerceIn(0f, 1f)); if (w > b) best[k] = w }
                }
            }
        }
        if (sphere) fillGaps(out, best, W, H)
        progress(1f)
        val top = ((90 - latT) * ppd).roundToInt()
        val left = if (lonSpan >= 360) 0 else Math.floorMod(((lonL + 180) * ppd).roundToInt(), fullW)
        return Canvas(out, W, H, fullW, left, top)
    }

    private fun norm180(a: Double): Double { var x = a % 360; if (x < -180) x += 360; if (x >= 180) x -= 360; return x }

    /** Multiplies a frame's brightness (colours kept, clipped at white). */
    private fun brighten(px: IntArray, k: Double) {
        val t = IntArray(256) { min(255, (it * k + 0.5).toInt()) }
        for (i in px.indices) { val c = px[i]; px[i] = (c and 0xFF000000.toInt()) or (t[c shr 16 and 255] shl 16) or (t[c shr 8 and 255] shl 8) or t[c and 255] }
    }

    private fun bilinear(px: IntArray, w: Int, h: Int, u: Double, v: Double): Int {
        val x0 = u.toInt(); val y0 = v.toInt(); val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val fx = (u - x0).toFloat(); val fy = (v - y0).toFloat()
        return mix(mix(px[y0 * w + x0], px[y0 * w + x1], fx), mix(px[y1 * w + x0], px[y1 * w + x1], fx), fy)
    }
    private fun mix(a: Int, b: Int, t: Float): Int {
        val s = 1 - t
        val r = ((a shr 16 and 255) * s + (b shr 16 and 255) * t).toInt()
        val g = ((a shr 8 and 255) * s + (b shr 8 and 255) * t).toInt()
        val bl = ((a and 255) * s + (b and 255) * t).toInt()
        return (255 shl 24) or (r shl 16) or (g shl 8) or bl
    }

    /** Anything the frames didn't reach (usually right at the poles) takes its row's average colour. */
    private fun fillGaps(out: IntArray, best: FloatArray, w: Int, h: Int) {
        val mean = IntArray(h) { 0 }; val has = BooleanArray(h)
        for (j in 0 until h) {
            var r = 0L; var g = 0L; var b = 0L; var n = 0
            for (i in 0 until w) { val k = j * w + i; if (best[k] > 0) { val c = out[k]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++ } }
            if (n > 0) { mean[j] = (255 shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt(); has[j] = true }
        }
        for (j in 0 until h) {
            val c = if (has[j]) mean[j] else {
                var d = 1; var found = 0xFF202020.toInt()
                while (d < h) { if (j - d >= 0 && has[j - d]) { found = mean[j - d]; break }; if (j + d < h && has[j + d]) { found = mean[j + d]; break }; d++ }
                found
            }
            for (i in 0 until w) { val k = j * w + i; if (best[k] == 0f) out[k] = c }
        }
    }

    /** Google's photo-sphere / panorama metadata (GPano), so viewers know how to show it. */
    fun xmp(w: Int, h: Int, fullW: Int, fullH: Int, left: Int, top: Int): String =
        """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">""" +
        """<rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"""" +
        """ GPano:ProjectionType="equirectangular" GPano:UsePanoramaViewer="True" GPano:CaptureSoftware="Dune"""" +
        """ GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h"""" +
        """ GPano:FullPanoWidthPixels="$fullW" GPano:FullPanoHeightPixels="$fullH"""" +
        """ GPano:CroppedAreaLeftPixels="$left" GPano:CroppedAreaTopPixels="$top"/></rdf:RDF></x:xmpmeta>"""

    /** Puts an XMP block into a JPEG, after its JFIF / Exif headers. */
    fun withXmp(jpeg: ByteArray, xml: String): ByteArray {
        val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xml.toByteArray()
        require(payload.size + 2 <= 65535)
        var p = 2
        while (p + 4 <= jpeg.size && jpeg[p] == 0xFF.toByte() && (jpeg[p + 1] == 0xE0.toByte() || jpeg[p + 1] == 0xE1.toByte())) {
            p += 2 + ((jpeg[p + 2].toInt() and 255) shl 8 or (jpeg[p + 3].toInt() and 255))
        }
        val len = payload.size + 2
        val seg = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), (len and 255).toByte()) + payload
        return jpeg.copyOfRange(0, p) + seg + jpeg.copyOfRange(p, jpeg.size)
    }

    private fun save(ctx: Context, bytes: ByteArray, xml: String, sphere: Boolean): Uri? {
        // location first (Exif), then the panorama metadata after it
        val tmp = File(ctx.cacheDir, "pano-out.jpg")
        tmp.writeBytes(bytes)
        Captures.where(ctx)?.let { loc -> runCatching { ExifInterface(tmp).apply { setGpsInfo(loc) }.saveAttributes() } }
        tmp.writeBytes(withXmp(tmp.readBytes(), xml))
        val name = (if (sphere) "Dune_360_" else "Dune_PANO_") + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, Captures.sub)
        }
        val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return null
        ctx.contentResolver.openOutputStream(u)?.use { it.write(tmp.readBytes()) }
        tmp.delete()
        return u
    }
}
