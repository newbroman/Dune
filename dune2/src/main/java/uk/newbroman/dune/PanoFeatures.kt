package uk.newbroman.dune

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Finds the same points in overlapping panorama frames (SIFT features, OpenCV), for [PanoAlign].
 * Frames are matched at 960 px on the long side with local contrast evened out (CLAHE) so dim corners and
 * bright windows both give points. Which frames overlap is taken loosely from the sensor (within 80°),
 * because the sensor's heading can be well out.
 */
object PanoFeatures {
    private val ready: Boolean by lazy { runCatching { OpenCVLoader.initLocal() }.getOrDefault(false) }
    fun available() = ready

    private const val LONG = 960
    private const val FEATURES = 2000
    private const val RATIO = 0.75
    private const val PAIR_DEG = 80.0

    fun match(files: List<File>, rots: List<FloatArray>, progress: (Float) -> Unit = {}): List<PanoAlign.Matches> {
        if (!ready || files.size < 2) return emptyList()
        val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(files[0].path, probe)
        val fw = probe.outWidth; val fh = probe.outHeight
        if (fw <= 0 || fh <= 0) return emptyList()
        val sc = LONG.toDouble() / max(fw, fh)
        val w = (fw * sc).roundToInt(); val h = (fh * sc).roundToInt()
        var sample = 1; while (max(fw, fh) / (sample * 2) >= LONG) sample *= 2
        val sift = SIFT.create(FEATURES, 3, 0.01, 10.0, 1.6)
        val clahe = Imgproc.createCLAHE(3.0, Size(8.0, 8.0))
        val pts = arrayOfNulls<FloatArray>(files.size); val desc = arrayOfNulls<Mat>(files.size)
        try {
            files.forEachIndexed { k, f ->
                val bm = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
                if (bm != null) {
                    val s = if (bm.width == w && bm.height == h) bm else Bitmap.createScaledBitmap(bm, w, h, true).also { if (it !== bm) bm.recycle() }
                    if (s.width == w && s.height == h) {
                        val rgba = Mat(); Utils.bitmapToMat(s, rgba)
                        val g = Mat(); Imgproc.cvtColor(rgba, g, Imgproc.COLOR_RGBA2GRAY); rgba.release()
                        clahe.apply(g, g)
                        val kp = MatOfKeyPoint(); val d = Mat()
                        sift.detectAndCompute(g, Mat(), kp, d); g.release()
                        val arr = kp.toArray(); kp.release()
                        if (arr.isNotEmpty() && !d.empty()) {
                            pts[k] = FloatArray(arr.size * 2) { i -> (if (i % 2 == 0) arr[i / 2].pt.x else arr[i / 2].pt.y).toFloat() }
                            desc[k] = d
                        } else d.release()
                    }
                    s.recycle()
                }
                progress(0.4f * (k + 1) / files.size)
            }
            val fwd = rots.map { Pano.forward(it) }
            val pairs = ArrayList<Pair<Int, Int>>()
            for (i in files.indices) for (j in i + 1 until files.size)
                if (desc[i] != null && desc[j] != null && Pano.angle(fwd[i], fwd[j]) < PAIR_DEG) pairs += i to j
            val bf = BFMatcher.create(Core.NORM_L2, false)
            val out = ArrayList<PanoAlign.Matches>()
            pairs.forEachIndexed { pi, (i, j) ->
                val knn = ArrayList<MatOfDMatch>()
                bf.knnMatch(desc[i], desc[j], knn, 2)
                val a = ArrayList<Point>(); val b = ArrayList<Point>()
                val pa = pts[i]!!; val pb = pts[j]!!
                for (m in knn) {
                    val two = m.toArray(); m.release()
                    if (two.size == 2 && two[0].distance < RATIO * two[1].distance) {
                        a += Point(pa[2 * two[0].queryIdx].toDouble(), pa[2 * two[0].queryIdx + 1].toDouble())
                        b += Point(pb[2 * two[0].trainIdx].toDouble(), pb[2 * two[0].trainIdx + 1].toDouble())
                    }
                }
                if (a.size >= 12) {
                    // first cut of wrong matches: a homography is close enough to a pure turn for this
                    val ma = MatOfPoint2f(*a.toTypedArray()); val mb = MatOfPoint2f(*b.toTypedArray()); val mask = Mat()
                    val hm = Calib3d.findHomography(ma, mb, Calib3d.RANSAC, 4.0, mask)
                    if (!hm.empty()) {
                        val keep = (0 until a.size).filter { mask.get(it, 0)[0] != 0.0 }
                        if (keep.size >= 12) out += PanoAlign.Matches(i, j,
                            FloatArray(keep.size * 2) { t -> (if (t % 2 == 0) a[keep[t / 2]].x else a[keep[t / 2]].y).toFloat() },
                            FloatArray(keep.size * 2) { t -> (if (t % 2 == 0) b[keep[t / 2]].x else b[keep[t / 2]].y).toFloat() }, w, h)
                    }
                    hm.release(); ma.release(); mb.release(); mask.release()
                }
                progress(0.4f + 0.2f * (pi + 1) / pairs.size)
            }
            return out
        } finally {
            desc.forEach { it?.release() }
        }
    }
}
