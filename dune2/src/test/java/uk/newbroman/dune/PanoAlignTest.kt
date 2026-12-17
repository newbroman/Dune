package uk.newbroman.dune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PanoAlignTest {
    private fun m(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> val r = i / 3; val c = i % 3; a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c] }
    private fun t(a: DoubleArray) = DoubleArray(9) { i -> a[(i % 3) * 3 + i / 3] }
    private fun angleDeg(a: DoubleArray, b: DoubleArray): Double { val d = m(a, t(b)); return Math.toDegrees(acos(((d[0] + d[4] + d[8] - 1) / 2).coerceIn(-1.0, 1.0))) }
    /** device → world for a camera looking at azimuth/elevation, phone upright (portrait). */
    private fun look(az: Double, el: Double): DoubleArray {
        val f = Pano.dir(az, el)                       // camera looks along -z
        val right = doubleArrayOf(cos(Math.toRadians(az)), -sin(Math.toRadians(az)), 0.0)
        val z = doubleArrayOf(-f[0], -f[1], -f[2])         // device y = z × x
        val up = doubleArrayOf(z[1] * right[2] - z[2] * right[1], z[2] * right[0] - z[0] * right[2], z[0] * right[1] - z[1] * right[0])
        return doubleArrayOf(right[0], up[0], z[0], right[1], up[1], z[1], right[2], up[2], z[2])
    }

    @Test fun putsFramesBackWhereTheCompassWasBent() {
        val rnd = Random(3)
        val targets = Pano.targets(true, 50.0, 64.0)
        val truth = targets.map { look(it.yaw + 20, it.pitch) }
        // sensor: heading off by up to ~35° depending on which way the phone faces, tilt off by ~1°
        val sensor = truth.mapIndexed { k, r ->
            val az = targets[k].yaw + 20
            val yawErr = Math.toRadians(30 * sin(Math.toRadians(az - 40)) + 5)
            val tilt = PanoAlign.expRot(rnd.nextGaussian() * 0.015, rnd.nextGaussian() * 0.015, yawErr)
            m(tilt, r)
        }
        val w = 720; val h = 960; val f = 0.85; val F = f * h
        // scene: points scattered over the sphere (walls, ceiling and floor all textured)
        val pts = List(6000) { val v = DoubleArray(3) { rnd.nextGaussian() }; val l = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
        fun project(r: DoubleArray, p: DoubleArray): Pair<Double, Double>? {
            val d = doubleArrayOf(r[0] * p[0] + r[3] * p[1] + r[6] * p[2], r[1] * p[0] + r[4] * p[1] + r[7] * p[2], r[2] * p[0] + r[5] * p[1] + r[8] * p[2])
            if (d[2] > -0.2) return null
            val u = (w - 1) / 2.0 + F * d[0] / -d[2]; val v = (h - 1) / 2.0 - F * d[1] / -d[2]
            return if (u in 0.0..(w - 1.0) && v in 0.0..(h - 1.0)) u to v else null
        }
        val ms = ArrayList<PanoAlign.Matches>()
        for (i in truth.indices) for (j in i + 1 until truth.size) {
            val a = ArrayList<Float>(); val b = ArrayList<Float>()
            for (p in pts) {
                val pa = project(truth[i], p) ?: continue; val pb = project(truth[j], p) ?: continue
                a += (pa.first + rnd.nextGaussian() * 0.7).toFloat(); a += (pa.second + rnd.nextGaussian() * 0.7).toFloat()
                if (rnd.nextDouble() < 0.25) { b += (rnd.nextDouble() * w).toFloat(); b += (rnd.nextDouble() * h).toFloat() }   // wrong match
                else { b += (pb.first + rnd.nextGaussian() * 0.7).toFloat(); b += (pb.second + rnd.nextGaussian() * 0.7).toFloat() }
            }
            if (a.size >= 24) ms += PanoAlign.Matches(i, j, a.toFloatArray(), b.toFloatArray(), w, h)
        }
        val res = PanoAlign.solve(sensor.map { r -> FloatArray(9) { r[it].toFloat() } }, ms, 0.97)
        assertNotNull(res); res!!
        println(res.log)
        assertEquals(truth.size, res.placed)
        assertEquals(0.85, res.f, 0.01)
        val got = res.rots.map { r -> DoubleArray(9) { r[it].toDouble() } }
        var worst = 0.0; var worstSensor = 0.0
        for (k in 1 until truth.size) {
            // compare each frame relative to the first (the first frame keeps the sensor's placement)
            val relT = m(t(truth[0]), truth[k])
            worst = maxOf(worst, angleDeg(m(t(got[0]), got[k]), relT))
            worstSensor = maxOf(worstSensor, angleDeg(m(t(sensor[0]), sensor[k]), relT))
        }
        println("worst frame: sensor %.1f° → aligned %.2f°".format(worstSensor, worst))
        assertTrue(worst < 0.3)
    }
}
