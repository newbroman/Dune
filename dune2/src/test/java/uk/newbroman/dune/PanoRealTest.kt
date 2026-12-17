package uk.newbroman.dune

import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/**
 * Stitches a real panorama's frames (Dune's "share frames" zip, unpacked, each frame also saved as raw big-endian
 * ARGB in <name>.argb) the way the phone does, so the stitcher can be tuned on real pictures.
 * Runs only with PANO_DIR set; writes raw ARGB to PANO_OUT with its size in PANO_OUT.txt.
 */
class PanoRealTest {
    @Test fun stitchRealFrames() {
        val dir = System.getenv("PANO_DIR"); assumeTrue(dir != null)
        val m = JSONObject(File(dir, "meta.json").readText())
        val fr = m.getJSONArray("frames")
        val fw = System.getenv("PANO_W")?.toInt() ?: 1440; val fh = System.getenv("PANO_H")?.toInt() ?: 1920
        fun load(i: Int): IntArray {
            val b = ByteBuffer.wrap(File(dir, fr.getJSONObject(i).getString("file").removeSuffix(".jpg") + ".argb").readBytes())
            return IntArray(fw * fh) { b.getInt() }
        }
        val rots0 = (0 until fr.length()).map { i -> val r = fr.getJSONObject(i).getJSONArray("r"); FloatArray(9) { r.getDouble(it).toFloat() } }
        val step = 4; val sw = fw / step; val sh = fh / step
        val gs = (0 until fr.length()).map { i -> val p = load(i); FloatArray(sw * sh) { k -> val c = p[(k / sw) * step * fw + (k % sw) * step]; ((c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f) } }
        val mode = System.getenv("PANO_MODE") ?: "full"
        val guess = System.getenv("PANO_F")?.toDoubleOrNull() ?: m.getDouble("fLong")
        var f0: Double; val rots: List<FloatArray>
        if (mode.contains("align")) {
            // matched points from PANO_MATCHES: "i j w h n" then a line of n x,y pairs for each frame
            val ls = File(dir, "matches.txt").readLines()
            val ms = (0 until ls.size / 3).map { k ->
                val hd = ls[3 * k].split(" ").map { it.toInt() }
                fun pts(l: String) = l.split(" ").map { it.toFloat() }.toFloatArray()
                PanoAlign.Matches(hd[0], hd[1], pts(ls[3 * k + 1]), pts(ls[3 * k + 2]), hd[2], hd[3])
            }
            val t = System.currentTimeMillis()
            val res = PanoAlign.solve(rots0, ms, guess)!!
            println("align: " + res.log + " in " + (System.currentTimeMillis() - t) + " ms")
            f0 = res.f; rots = res.rots
        } else {
            f0 = if (mode.contains("nocal")) guess else Pano.calibrate(rots0, gs, sw, sh, guess)
            println("lens %.4f (start %.4f) score %.3f".format(f0, guess, Pano.lastScore))
            rots = if (mode.contains("norefine")) rots0 else Pano.refine(rots0, gs, sw, sh, f0)
            println("refine: " + Pano.lastRefine)
        }
        val gain = Pano.gains(rots, gs, sw, sh, f0)
        val c = Pano.compose(rots, fw, fh, true, m.getDouble("startAz"), f0, {}, gain) { n -> load(n) }
        val out = File(System.getenv("PANO_OUT") ?: "pano-out.argb")
        val bb = ByteBuffer.allocate(c.px.size * 4); c.px.forEach { bb.putInt(it) }
        out.writeBytes(bb.array()); File(out.path + ".txt").writeText("${c.w} ${c.h}")
    }
}
