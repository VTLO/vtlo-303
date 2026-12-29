package com.vtlo.intro

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The opening animation, as geometry only, so the desktop and Android draw the same thing
 * (js/intro.js is its browser twin). A sphere wearing the picture is cut into 54 jigsaw
 * pieces: they fly in, the sphere turns, then it comes apart over two working diagrams,
 * a cam sequencer turned into a pulse train and potential flow around a cylinder.
 */
object Intro {
    const val DURATION = 7.0f
    private const val FADE = 0.6f

    /** Where a tap jumps to: the start of the final fade. */
    const val SKIP_TO = DURATION - FADE

    /** The picture, 1:1, to be mapped with [Triangle.uv] (0..1). */
    fun picture(): java.io.InputStream = Intro::class.java.getResourceAsStream("/intro.jpg")!!

    class Triangle(val xy: FloatArray, val uv: FloatArray, val light: Float)
    class Piece(val triangles: List<Triangle>, val outline: List<FloatArray>, val alpha: Float, val depth: Float)

    /** The diagrams are drawn with these three. Colours are 0xAARRGGBB. */
    interface Pen {
        fun line(points: FloatArray, color: Int, width: Float)
        fun dot(x: Float, y: Float, radius: Float, color: Int)
        fun text(s: String, x: Float, y: Float, size: Float, color: Int)
    }

    /** Opacity of the whole overlay at time [t] (seconds). */
    fun overlayAlpha(t: Float) = ((DURATION - t) / FADE).coerceIn(0f, 1f)

    // ─── Puzzle sphere ───────────────────────────────────────

    private class Cut(
        val points: Array<FloatArray>, // unit vectors
        val tris: IntArray,
        val rim: IntArray, // indices of the jigsaw outline, in order
        val center: FloatArray,
        val spin: FloatArray,
        val order: Float,
    )

    private val cuts: List<Cut> by lazy { cut() }

    // A jigsaw tab along one edge: (distance along, distance across).
    private val TAB = floatArrayOf(0.36f, 0f, 0.41f, 0.06f, 0.35f, 0.14f, 0.38f, 0.21f, 0.5f, 0.24f, 0.62f, 0.21f, 0.65f, 0.14f, 0.59f, 0.06f, 0.64f, 0f)

    /** Deterministic noise in 0..1, the same as in js/intro.js. */
    private fun noise(n: Int): Float {
        val v = sin(n * 12.9898) * 43758.5453
        return (v - kotlin.math.floor(v)).toFloat()
    }

    private fun cut(): List<Cut> {
        val out = ArrayList<Cut>()
        for (face in 0 until 6) for (j in 0 until 3) for (i in 0 until 3) {
            val id = face * 9 + j * 3 + i
            val poly = ArrayList<FloatArray>()
            // Inner edges carry a tab, its direction fixed per edge so both neighbours agree; face borders stay straight.
            fun edge(x0: Float, y0: Float, x1: Float, y1: Float, inner: Boolean, key: Int) {
                poly += floatArrayOf(x0, y0)
                if (!inner) { poly += floatArrayOf((x0 + x1) / 2, (y0 + y1) / 2); return }
                val vertical = x0 == x1
                val side = if (noise(key) < 0.5f) -1f else 1f
                val forward = if (vertical) y1 > y0 else x1 > x0
                val n = TAB.size / 2
                for (k in 0 until n) {
                    val p = if (forward) k else n - 1 - k
                    val a = TAB[p * 2]; val b = TAB[p * 2 + 1] * side
                    if (vertical) poly += floatArrayOf(x0 + b, min(y0, y1) + a) else poly += floatArrayOf(min(x0, x1) + a, y0 + b)
                }
            }
            val x = i.toFloat(); val y = j.toFloat()
            edge(x, y, x + 1, y, j > 0, face * 100 + j * 10 + i)
            edge(x + 1, y, x + 1, y + 1, i < 2, face * 100 + 50 + j * 10 + i + 1)
            edge(x + 1, y + 1, x, y + 1, j < 2, face * 100 + (j + 1) * 10 + i)
            edge(x, y + 1, x, y, i > 0, face * 100 + 50 + j * 10 + i)

            val pts = ArrayList(poly)
            val tris = ArrayList<Int>()
            val mids = HashMap<Long, Int>()
            fun mid(a: Int, b: Int) = mids.getOrPut(min(a, b).toLong() * 100000 + max(a, b)) {
                pts += floatArrayOf((pts[a][0] + pts[b][0]) / 2, (pts[a][1] + pts[b][1]) / 2); pts.size - 1
            }
            // Split the longest edge until each triangle follows the curve of the sphere.
            fun add(a: Int, b: Int, c: Int, depth: Int) {
                fun len(p: Int, q: Int): Float { val dx = pts[p][0] - pts[q][0]; val dy = pts[p][1] - pts[q][1]; return dx * dx + dy * dy }
                val ab = len(a, b); val bc = len(b, c); val ca = len(c, a)
                val longest = max(ab, max(bc, ca))
                if (longest <= 0.16f || depth >= 6) { tris += a; tris += b; tris += c; return }
                when (longest) {
                    ab -> { val m = mid(a, b); add(a, m, c, depth + 1); add(m, b, c, depth + 1) }
                    bc -> { val m = mid(b, c); add(a, b, m, depth + 1); add(a, m, c, depth + 1) }
                    else -> { val m = mid(c, a); add(a, b, m, depth + 1); add(m, b, c, depth + 1) }
                }
            }
            val ears = earClip(poly)
            for (k in ears.indices step 3) add(ears[k], ears[k + 1], ears[k + 2], 0)

            val sphere = Array(pts.size) { onSphere(face, pts[it][0], pts[it][1]) }
            val center = onSphere(face, i + 0.5f, j + 0.5f)
            val spin = normalize(floatArrayOf(noise(id + 1) - 0.5f, noise(id + 2) - 0.5f, noise(id + 3) - 0.5f))
            out += Cut(sphere, tris.toIntArray(), IntArray(poly.size) { it }, center, spin, noise(id + 4))
        }
        return out
    }

    private fun cross(o: FloatArray, a: FloatArray, b: FloatArray) = (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    /** Triangulates a counter-clockwise simple polygon. */
    private fun earClip(p: List<FloatArray>): IntArray {
        val left = ArrayList<Int>(p.indices.toList())
        val out = ArrayList<Int>()
        var guard = 0
        while (left.size > 3 && guard++ < 1000) {
            val n = left.size
            val ear = (0 until n).firstOrNull { k ->
                val a = left[(k + n - 1) % n]; val b = left[k]; val c = left[(k + 1) % n]
                cross(p[a], p[b], p[c]) > 1e-6f && left.none { q ->
                    q != a && q != b && q != c && cross(p[a], p[b], p[q]) >= 0 && cross(p[b], p[c], p[q]) >= 0 && cross(p[c], p[a], p[q]) >= 0
                }
            } ?: break
            out += left[(ear + n - 1) % n]; out += left[ear]; out += left[(ear + 1) % n]
            left.removeAt(ear)
        }
        if (left.size == 3) out += left
        return out.toIntArray()
    }

    private fun onSphere(face: Int, s: Float, t: Float): FloatArray {
        // Equal-angle cube sphere.
        val a = kotlin.math.tan((s / 3 - 0.5) * PI / 2).toFloat()
        val b = kotlin.math.tan((t / 3 - 0.5) * PI / 2).toFloat()
        return normalize(
            when (face) {
                0 -> floatArrayOf(a, b, 1f)
                1 -> floatArrayOf(-a, b, -1f)
                2 -> floatArrayOf(1f, b, -a)
                3 -> floatArrayOf(-1f, b, a)
                4 -> floatArrayOf(a, 1f, -b)
                else -> floatArrayOf(a, -1f, b)
            },
        )
    }

    private fun normalize(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-6f)
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

    private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }

    /** The pieces at time [t] for a [w] × [h] surface, farthest first. */
    fun pieces(t: Float, w: Float, h: Float): List<Piece> {
        val radius = min(w, h) * 0.40f
        val yaw = -0.7f * (1 - ease(t / 2.9f)) + 0.5f * ease((t - 2.9f) / 3f)
        val pitch = 0.18f * sin(t * 1.3f) * (1 - ease((t - 1.4f) / 1.4f))
        val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        fun view(x: Float, y: Float, z: Float): FloatArray {
            val x1 = x * cy + z * sy; val z1 = -x * sy + z * cy
            return floatArrayOf(x1, y * cp - z1 * sp, y * sp + z1 * cp)
        }
        val out = ArrayList<Piece>(cuts.size)
        for (c in cuts) {
            val arrive = 1 - ease((t - c.order * 0.4f) / 1.3f) // 1 = still away, 0 = in place
            val leave = ease((t - 2.9f - c.order * 0.7f) / 1.9f)
            val away = arrive * 1.7f + leave * 2.6f
            val angle = arrive * 2.6f + leave * (2f + c.order * 3f)
            val alpha = (1 - arrive * arrive) * (1 - ease((leave - 0.45f) / 0.55f))
            if (alpha <= 0.01f) continue
            val ca = cos(angle); val sa = sin(angle)
            val (ax, ay, az) = c.spin
            val mid = c.center
            val pos = Array(c.points.size) { n ->
                val p = c.points[n]
                // Tumble about the piece's own centre (Rodrigues), then push it out from the sphere's.
                val vx = p[0] - mid[0]; val vy = p[1] - mid[1]; val vz = p[2] - mid[2]
                val dot = (ax * vx + ay * vy + az * vz) * (1 - ca)
                val rx = vx * ca + (ay * vz - az * vy) * sa + ax * dot
                val ry = vy * ca + (az * vx - ax * vz) * sa + ay * dot
                val rz = vz * ca + (ax * vy - ay * vx) * sa + az * dot
                view(mid[0] * (1 + away) + rx, mid[1] * (1 + away) + ry, mid[2] * (1 + away) + rz)
            }
            val screen = Array(pos.size) { n ->
                val k = 6f / (6f - pos[n][2]).coerceAtLeast(1.2f)
                floatArrayOf(w / 2 + pos[n][0] * radius * k, h / 2 - pos[n][1] * radius * k)
            }
            val solid = away < 0.02f
            val tris = ArrayList<Triangle>(c.tris.size / 3)
            var depth = 0f
            for (k in c.tris.indices step 3) {
                val i0 = c.tris[k]; val i1 = c.tris[k + 1]; val i2 = c.tris[k + 2]
                val p = pos[i0]; val q = pos[i1]; val r = pos[i2]
                val ux = q[0] - p[0]; val uy = q[1] - p[1]; val uz = q[2] - p[2]
                val vx = r[0] - p[0]; val vy = r[1] - p[1]; val vz = r[2] - p[2]
                var n = normalize(floatArrayOf(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx))
                // Point the normal away from the sphere, whichever way the face was wound.
                val o = view(mid[0], mid[1], mid[2])
                val rest = view(c.points[i0][0], c.points[i0][1], c.points[i0][2])
                val inner = solid && n[0] * rest[0] + n[1] * rest[1] + n[2] * rest[2] < 0
                if (inner) n = floatArrayOf(-n[0], -n[1], -n[2])
                if (solid && n[2] < -0.05f) continue
                depth += (p[2] + q[2] + r[2]) / 3 + o[2] * 0.001f
                val light = (0.35f + 0.65f * abs(n[2] * 0.8f - n[0] * 0.35f + n[1] * 0.45f)).coerceIn(0f, 1f)
                val uv = FloatArray(6)
                intArrayOf(i0, i1, i2).forEachIndexed { e, id ->
                    uv[e * 2] = (0.5f + 0.5f * c.points[id][0]).coerceIn(0f, 1f)
                    uv[e * 2 + 1] = (0.5f - 0.5f * c.points[id][1]).coerceIn(0f, 1f)
                }
                tris += Triangle(floatArrayOf(screen[i0][0], screen[i0][1], screen[i1][0], screen[i1][1], screen[i2][0], screen[i2][1]), uv, light)
            }
            if (tris.isEmpty()) continue
            // The jigsaw seam, only where the surface faces the viewer.
            val outline = ArrayList<FloatArray>()
            var run = ArrayList<Float>()
            for (k in 0..c.rim.size) {
                val id = c.rim[k % c.rim.size]
                val rest = view(c.points[id][0], c.points[id][1], c.points[id][2])
                if (!solid || rest[2] > 0.1f) { run.add(screen[id][0]); run.add(screen[id][1]) }
                else { if (run.size >= 4) outline += run.toFloatArray(); run = ArrayList() }
            }
            if (run.size >= 4) outline += run.toFloatArray()
            out += Piece(tris, outline, alpha, depth / tris.size)
        }
        out.sortBy { it.depth }
        return out
    }

    // ─── Diagrams ────────────────────────────────────────────

    private const val INK = 0xE8E4DC
    private const val ACCENT = 0xFFA12E
    private const val CYAN = 0x22C7D6
    private val PATTERN = booleanArrayOf(true, false, false, true, false, false, true, true, false, false, true, false, true, false, true, false)

    /** Flow paths around a cylinder of radius [A] in a unit stream, sampled at equal time steps. */
    private const val A = 46f
    private val flows: List<FloatArray> by lazy {
        floatArrayOf(-104f, -76f, -52f, -32f, -16f, -5f, 5f, 16f, 32f, 52f, 76f, 104f).map { y0 ->
            var x = -185f; var y = y0
            val path = ArrayList<Float>()
            fun velocity(px: Float, py: Float): Pair<Float, Float> {
                val r2 = max(px * px + py * py, A * A)
                val k = A * A / (r2 * r2)
                return (1 - k * (px * px - py * py)) to (-k * 2 * px * py)
            }
            var n = 0
            while (x < 185f && n++ < 2000) {
                path += x; path += y
                val (u, v) = velocity(x, y)
                val (u2, v2) = velocity(x + u * 2f, y + v * 2f)
                x += u2 * 4f; y += v2 * 4f
            }
            path.toFloatArray()
        }
    }

    /** Draws both diagrams at time [t]; side by side on a wide surface, stacked on a tall one. */
    fun diagrams(t: Float, w: Float, h: Float, pen: Pen) {
        val shown = ease((t - 2.6f) / 1.0f)
        if (shown <= 0f) return
        val wide = w >= h
        val size = if (wide) min(w / 2, h) else min(w, h / 2)
        val s = size / 400f
        fun at(panel: Int): Frame {
            val cx = if (wide) w * (0.25f + 0.5f * panel) else w / 2
            val cy = if (wide) h / 2 else h * (0.25f + 0.5f * panel)
            return Frame(pen, cx - 200 * s, cy - 200 * s, s, shown)
        }
        rhythm(at(0), t)
        flow(at(1), t)
    }

    /** A 400 × 400 drawing box placed on the surface. */
    private class Frame(val pen: Pen, val x0: Float, val y0: Float, val s: Float, val alpha: Float) {
        fun color(rgb: Int, a: Float = 1f) = ((a * alpha * 255).toInt().coerceIn(0, 255) shl 24) or rgb
        fun line(rgb: Int, a: Float, width: Float, vararg p: Float) =
            pen.line(FloatArray(p.size) { (if (it % 2 == 0) x0 else y0) + p[it] * s }, color(rgb, a), width * s)
        fun dot(x: Float, y: Float, r: Float, rgb: Int, a: Float = 1f) = pen.dot(x0 + x * s, y0 + y * s, r * s, color(rgb, a))
        fun text(str: String, x: Float, y: Float, size: Float, rgb: Int, a: Float = 1f) = pen.text(str, x0 + x * s, y0 + y * s, size * s, color(rgb, a))
        fun circle(cx: Float, cy: Float, r: Float, rgb: Int, a: Float, width: Float) =
            line(rgb, a, width, *FloatArray(98) { val q = (it / 2) * 2 * PI.toFloat() / 48; if (it % 2 == 0) cx + r * cos(q) else cy + r * sin(q) })
    }

    private fun rhythm(f: Frame, t: Float) {
        val step = t * 138f * 4 / 60 // sixteenth notes at 138 BPM
        val turn = step / 16 * 2 * PI.toFloat()
        val now = step.toInt() % 16
        f.text("MECHANICAL RHYTHM → DIGITAL", 24f, 30f, 17f, INK)
        // Cam drum: a raised lobe per note, read by a follower at the top.
        val cx = 130f; val cy = 165f
        fun lobe(u: Float): Float { val i = u.toInt() % 16; val d = u - u.toInt(); return if (PATTERN[i]) sin(d * PI.toFloat()) * 16 else 0f }
        val cam = FloatArray(2 * 161)
        for (k in 0..160) {
            val u = k / 10f
            val q = u / 16 * 2 * PI.toFloat() - turn - PI.toFloat() / 2
            val r = 62 + lobe(u % 16)
            cam[k * 2] = cx + r * cos(q); cam[k * 2 + 1] = cy + r * sin(q)
        }
        f.line(INK, 0.95f, 2f, *cam)
        for (i in 0 until 16) {
            val q = i / 16f * 2 * PI.toFloat() - turn - PI.toFloat() / 2
            f.line(INK, 0.25f, 1f, cx + 12 * cos(q), cy + 12 * sin(q), cx + 56 * cos(q), cy + 56 * sin(q))
        }
        f.circle(cx, cy, 12f, ACCENT, 1f, 2.5f)
        val lift = lobe(step % 16)
        val tip = cy - 62 - lift
        f.line(ACCENT, 1f, 3f, cx, tip, cx, tip - 26)
        f.line(ACCENT, 1f, 3f, cx - 12, tip - 26, cx + 12, tip - 26)
        f.dot(cx, tip, 4f, ACCENT)
        // A pinion on a linkage, turning twice as fast.
        val gx = 250f; val gy = 165f
        val gear = FloatArray(2 * 65)
        for (k in 0..64) {
            val q = k / 64f * 2 * PI.toFloat() + turn * 2
            val r = if ((k / 4) % 2 == 0) 38f else 30f
            gear[k * 2] = gx + r * cos(q); gear[k * 2 + 1] = gy + r * sin(q)
        }
        f.line(INK, 0.7f, 1.5f, *gear)
        f.circle(gx, gy, 8f, INK, 0.7f, 1.5f)
        f.line(INK, 0.4f, 1f, cx + 80, cy, gx - 40, cy)
        f.text("cam: 1 turn = 16 steps", 225f, 100f, 12f, INK, 0.7f)
        f.text("follower lift → gate", 225f, 232f, 12f, INK, 0.7f)
        // The same rhythm as bits.
        val wave = ArrayList<Float>()
        for (i in 0 until 16) {
            val x = 24f + i * 22
            val top = if (PATTERN[i]) 272f else 304f
            wave += listOf(x, 304f, x, top, x + 13, top, x + 13, 304f, x + 22, 304f)
            f.line(if (i == now) ACCENT else INK, if (PATTERN[i]) 1f else 0.3f, if (i == now) 9f else 7f, x + 3, 330f, x + 13, 330f)
            f.text(if (PATTERN[i]) "1" else "0", x + 4, 352f, 12f, if (i == now) ACCENT else INK, 0.8f)
        }
        f.line(CYAN, 1f, 2f, *wave.toFloatArray())
        val head = 24f + (step % 16) * 22
        f.line(ACCENT, 0.9f, 1.5f, head, 262f, head, 338f)
        f.text("Δt = 60 / (138 × 4) = 108.7 ms", 24f, 380f, 14f, INK, 0.85f)
    }

    private fun flow(f: Frame, t: Float) {
        f.text("FLUID MECHANICS · POTENTIAL FLOW", 24f, 30f, 17f, INK)
        val cx = 200f; val cy = 195f
        for ((n, path) in flows.withIndex()) {
            val count = path.size / 2
            val moved = FloatArray(path.size) { path[it] + if (it % 2 == 0) cx else cy }
            f.line(CYAN, 0.45f, 1.2f, *moved)
            // Particles share one clock, so they bunch and stretch with the local speed.
            for (k in 0 until 5) {
                val at = ((t * 30 + k * count / 5f + n * 7) % count).toInt()
                f.dot(moved[at * 2], moved[at * 2 + 1], 2.6f, INK)
            }
        }
        f.circle(cx, cy, A, ACCENT, 1f, 2.5f)
        f.dot(cx - A, cy, 4f, ACCENT)
        f.dot(cx + A, cy, 4f, ACCENT)
        f.text("v = 0", cx - A - 40, cy + 4, 12f, ACCENT)
        f.text("v = 2U", cx - 18, cy - A + 18, 12f, ACCENT)
        f.text("U →", 24f, 62f, 14f, CYAN)
        f.text("ψ = U (r − a²/r) sin θ", 24f, 352f, 15f, INK, 0.9f)
        f.text("p + ½ρv² = const  (Bernoulli)", 24f, 376f, 15f, INK, 0.9f)
    }
}
