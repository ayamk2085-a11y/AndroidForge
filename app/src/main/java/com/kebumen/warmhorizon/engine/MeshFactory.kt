package com.kebumen.warmhorizon.engine

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.VertexBuffer
import com.kebumen.warmhorizon.data.KebumenWorld
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class MeshData(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val indices: IntArray
) {
    val vertexCount: Int get() = positions.size / 3

    fun computeBox(): Box {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in positions.indices step 3) {
            minX = min(minX, positions[i]); maxX = max(maxX, positions[i])
            minY = min(minY, positions[i + 1]); maxY = max(maxY, positions[i + 1])
            minZ = min(minZ, positions[i + 2]); maxZ = max(maxZ, positions[i + 2])
        }
        return Box(
            (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f,
            max(0.05f, (maxX - minX) * 0.5f), max(0.05f, (maxY - minY) * 0.5f), max(0.05f, (maxZ - minZ) * 0.5f)
        )
    }

    fun toFilamentBuffers(engine: Engine): Triple<VertexBuffer, IndexBuffer, Box> {
        val tangents = FloatArray(vertexCount * 4)
        for (i in 0 until vertexCount) {
            val q = normalToQuat(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2])
            tangents[i * 4] = q[0]; tangents[i * 4 + 1] = q[1]; tangents[i * 4 + 2] = q[2]; tangents[i * 4 + 3] = q[3]
        }

        val vb = VertexBuffer.Builder()
            .vertexCount(vertexCount)
            .bufferCount(3)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 1, VertexBuffer.AttributeType.FLOAT4, 0, 16)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 2, VertexBuffer.AttributeType.FLOAT4, 0, 16)
            .build(engine)

        vb.setBufferAt(engine, 0, floatBuffer(positions))
        vb.setBufferAt(engine, 1, floatBuffer(tangents))
        vb.setBufferAt(engine, 2, floatBuffer(colors))

        val ib = IndexBuffer.Builder()
            .indexCount(indices.size)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, intBuffer(indices))
        return Triple(vb, ib, computeBox())
    }

    private fun floatBuffer(arr: FloatArray): ByteBuffer = ByteBuffer.allocateDirect(arr.size * 4)
        .order(ByteOrder.nativeOrder()).apply { asFloatBuffer().put(arr); rewind() }

    private fun intBuffer(arr: IntArray): ByteBuffer = ByteBuffer.allocateDirect(arr.size * 4)
        .order(ByteOrder.nativeOrder()).apply { asIntBuffer().put(arr); rewind() }

    private fun normalToQuat(nx: Float, ny: Float, nz: Float): FloatArray {
        val len = max(1e-5f, sqrt(nx * nx + ny * ny + nz * nz))
        val z0 = nx / len; val z1 = ny / len; val z2 = nz / len
        val ux = if (abs(z1) > 0.98f) 1f else 0f
        val uy = if (abs(z1) > 0.98f) 0f else 1f
        val uz = 0f
        var x0 = uy * z2 - uz * z1; var x1 = uz * z0 - ux * z2; var x2 = ux * z1 - uy * z0
        val xl = max(1e-5f, sqrt(x0 * x0 + x1 * x1 + x2 * x2))
        x0 /= xl; x1 /= xl; x2 /= xl
        val y0 = z1 * x2 - z2 * x1; val y1 = z2 * x0 - z0 * x2; val y2 = z0 * x1 - z1 * x0

        val trace = x0 + y1 + z2
        val qx: Float; val qy: Float; val qz: Float; val qw: Float
        if (trace > 0f) {
            val s = 0.5f / sqrt(trace + 1f)
            qw = 0.25f / s; qx = (y2 - z1) * s; qy = (z0 - x2) * s; qz = (x1 - y0) * s
        } else if (x0 > y1 && x0 > z2) {
            val s = 2f * sqrt(1f + x0 - y1 - z2)
            qw = (y2 - z1) / s; qx = 0.25f * s; qy = (y0 + x1) / s; qz = (z0 + x2) / s
        } else if (y1 > z2) {
            val s = 2f * sqrt(1f + y1 - x0 - z2)
            qw = (z0 - x2) / s; qx = (y0 + x1) / s; qy = 0.25f * s; qz = (z1 + y2) / s
        } else {
            val s = 2f * sqrt(1f + z2 - x0 - y1)
            qw = (x1 - y0) / s; qx = (z0 + x2) / s; qy = (z1 + y2) / s; qz = 0.25f * s
        }
        val ql = max(1e-5f, sqrt(qx * qx + qy * qy + qz * qz + qw * qw))
        return floatArrayOf(qx / ql, qy / ql, qz / ql, qw / ql)
    }
}

object MeshFactory {
    fun buildTerrain(segments: Int = 96): MeshData {
        val size = KebumenWorld.WORLD_SIZE
        val step = size / segments
        val half = size / 2f
        val count = (segments + 1) * (segments + 1)
        val pos = FloatArray(count * 3)
        val nrm = FloatArray(count * 3)
        val col = FloatArray(count * 4)
        val idx = IntArray(segments * segments * 6)

        var k = 0
        for (zi in 0..segments) {
            val z = -half + zi * step
            for (xi in 0..segments) {
                val x = -half + xi * step
                val y = KebumenWorld.terrainHeight(x, z)
                pos[k * 3] = x; pos[k * 3 + 1] = y; pos[k * 3 + 2] = z

                val hL = KebumenWorld.terrainHeight(x - 0.8f, z)
                val hR = KebumenWorld.terrainHeight(x + 0.8f, z)
                val hD = KebumenWorld.terrainHeight(x, z - 0.8f)
                val hU = KebumenWorld.terrainHeight(x, z + 0.8f)
                val nx = hL - hR; val ny = 1.6f; val nz = hD - hU
                val nl = max(1e-5f, sqrt(nx * nx + ny * ny + nz * nz))
                nrm[k * 3] = nx / nl; nrm[k * 3 + 1] = ny / nl; nrm[k * 3 + 2] = nz / nl

                val c = KebumenWorld.biomeColor(x, z, y)
                col[k * 4] = c[0]; col[k * 4 + 1] = c[1]; col[k * 4 + 2] = c[2]; col[k * 4 + 3] = 1f
                k++
            }
        }
        var t = 0
        for (zi in 0 until segments) {
            for (xi in 0 until segments) {
                val p0 = zi * (segments + 1) + xi
                val p1 = p0 + 1
                val p2 = (zi + 1) * (segments + 1) + xi
                val p3 = p2 + 1
                idx[t++] = p0; idx[t++] = p2; idx[t++] = p1
                idx[t++] = p1; idx[t++] = p2; idx[t++] = p3
            }
        }
        return MeshData(pos, nrm, col, idx)
    }

    fun buildFlatPlane(size: Float, rgba: FloatArray): MeshData {
        val h = size * 0.5f
        return MeshData(
            floatArrayOf(-h, 0f, -h, h, 0f, -h, -h, 0f, h, h, 0f, h),
            floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f),
            floatArrayOf(
                rgba[0], rgba[1], rgba[2], rgba[3],
                rgba[0], rgba[1], rgba[2], rgba[3],
                rgba[0], rgba[1], rgba[2], rgba[3],
                rgba[0], rgba[1], rgba[2], rgba[3]
            ),
            intArrayOf(0, 2, 1, 1, 2, 3)
        )
    }

    fun buildBox(w: Float, h: Float, d: Float, rgba: FloatArray): MeshData {
        val hx = w / 2f; val hy = h / 2f; val hz = d / 2f
        val faces = listOf(
            Triple(floatArrayOf(0f, 0f, 1f), arrayOf(floatArrayOf(-hx, -hy, hz), floatArrayOf(hx, -hy, hz), floatArrayOf(hx, hy, hz), floatArrayOf(-hx, hy, hz)), 1f),
            Triple(floatArrayOf(0f, 0f, -1f), arrayOf(floatArrayOf(hx, -hy, -hz), floatArrayOf(-hx, -hy, -hz), floatArrayOf(-hx, hy, -hz), floatArrayOf(hx, hy, -hz)), 1f),
            Triple(floatArrayOf(1f, 0f, 0f), arrayOf(floatArrayOf(hx, -hy, hz), floatArrayOf(hx, -hy, -hz), floatArrayOf(hx, hy, -hz), floatArrayOf(hx, hy, hz)), 1f),
            Triple(floatArrayOf(-1f, 0f, 0f), arrayOf(floatArrayOf(-hx, -hy, -hz), floatArrayOf(-hx, -hy, hz), floatArrayOf(-hx, hy, hz), floatArrayOf(-hx, hy, -hz)), 1f),
            Triple(floatArrayOf(0f, 1f, 0f), arrayOf(floatArrayOf(-hx, hy, hz), floatArrayOf(hx, hy, hz), floatArrayOf(hx, hy, -hz), floatArrayOf(-hx, hy, -hz)), 1f),
            Triple(floatArrayOf(0f, -1f, 0f), arrayOf(floatArrayOf(-hx, -hy, -hz), floatArrayOf(hx, -hy, -hz), floatArrayOf(hx, -hy, hz), floatArrayOf(-hx, -hy, hz)), 1f)
        )
        val pos = FloatArray(24 * 3); val nrm = FloatArray(24 * 3); val col = FloatArray(24 * 4); val idx = IntArray(36)
        var v = 0; var i = 0
        for ((n, pts, _) in faces) {
            val base = v
            for (p in pts) {
                pos[v * 3] = p[0]; pos[v * 3 + 1] = p[1] + hy; pos[v * 3 + 2] = p[2]
                nrm[v * 3] = n[0]; nrm[v * 3 + 1] = n[1]; nrm[v * 3 + 2] = n[2]
                col[v * 4] = rgba[0]; col[v * 4 + 1] = rgba[1]; col[v * 4 + 2] = rgba[2]; col[v * 4 + 3] = rgba[3]
                v++
            }
            idx[i++] = base; idx[i++] = base + 1; idx[i++] = base + 2
            idx[i++] = base; idx[i++] = base + 2; idx[i++] = base + 3
        }
        return MeshData(pos, nrm, col, idx)
    }

    fun buildPrism(rBottom: Float, rTop: Float, h: Float, sides: Int, rgba: FloatArray): MeshData {
        val posList = ArrayList<Float>(); val nrmList = ArrayList<Float>()
        val colList = ArrayList<Float>(); val idxList = ArrayList<Int>()

        for (s in 0 until sides) {
            val a0 = (s.toFloat() / sides) * (2f * PI.toFloat())
            val a1 = ((s + 1).toFloat() / sides) * (2f * PI.toFloat())
            val mid = (a0 + a1) * 0.5f
            val nx = cos(mid); val nz = sin(mid)
            val base = posList.size / 3
            val pts = arrayOf(
                floatArrayOf(cos(a0) * rBottom, 0f, sin(a0) * rBottom),
                floatArrayOf(cos(a1) * rBottom, 0f, sin(a1) * rBottom),
                floatArrayOf(cos(a1) * rTop, h, sin(a1) * rTop),
                floatArrayOf(cos(a0) * rTop, h, sin(a0) * rTop)
            )
            for (p in pts) {
                posList.add(p[0]); posList.add(p[1]); posList.add(p[2])
                nrmList.add(nx); nrmList.add(0.25f); nrmList.add(nz)
                colList.add(rgba[0]); colList.add(rgba[1]); colList.add(rgba[2]); colList.add(rgba[3])
            }
            idxList.addAll(listOf(base, base + 1, base + 2, base, base + 2, base + 3))
        }
        // Top cap
        val topCenter = posList.size / 3
        posList.addAll(listOf(0f, h, 0f)); nrmList.addAll(listOf(0f, 1f, 0f))
        colList.addAll(listOf(rgba[0], rgba[1], rgba[2], rgba[3]))
        for (s in 0 until sides) {
            val a = (s.toFloat() / sides) * (2f * PI.toFloat())
            posList.addAll(listOf(cos(a) * rTop, h, sin(a) * rTop))
            nrmList.addAll(listOf(0f, 1f, 0f))
            colList.addAll(listOf(rgba[0], rgba[1], rgba[2], rgba[3]))
        }
        for (s in 0 until sides) {
            idxList.addAll(listOf(topCenter, topCenter + 1 + ((s + 1) % sides), topCenter + 1 + s))
        }
        return MeshData(posList.toFloatArray(), nrmList.toFloatArray(), colList.toFloatArray(), idxList.toIntArray())
    }
}
