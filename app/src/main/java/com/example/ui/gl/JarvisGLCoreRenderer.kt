package com.example.ui.gl

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.components.JarvisCoreState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hardware-accelerated OpenGL ES 2.0/3.0 3D Holographic Icosphere & Tesseract Core Renderer.
 * Renders a glowing 3D geodesic polyhedron with real perspective matrix projection,
 * audio-reactive vertex displacement, and counter-rotating orbital rings.
 */
class JarvisGLCoreRenderer : GLSurfaceView.Renderer {

    @Volatile
    var audioLevel: Float = 0f

    @Volatile
    var coreState: JarvisCoreState = JarvisCoreState.STANDBY

    @Volatile
    var isPowerSaveThrottled: Boolean = false

    private val projectionMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val tempMatrix = FloatArray(16)

    private var programId = 0
    private var aPositionLoc = 0
    private var uMvpMatrixLoc = 0
    private var uColorLoc = 0
    private var uPointSizeLoc = 0

    private lateinit var icosphereVertexBuffer: FloatBuffer
    private lateinit var icosphereIndexBuffer: ShortBuffer
    private var icosphereIndexCount = 0
    private var icosphereVertexCount = 0

    private lateinit var outerRingVertexBuffer: FloatBuffer
    private var outerRingVertexCount = 0

    private var startTimeNs = System.nanoTime()

    private val vertexShaderCode = """
        uniform mat4 uMVPMatrix;
        uniform float uPointSize;
        attribute vec4 aPosition;
        void main() {
            gl_Position = uMVPMatrix * aPosition;
            gl_PointSize = uPointSize;
        }
    """.trimIndent()

    private val fragmentShaderCode = """
        precision mediump float;
        uniform vec4 uColor;
        void main() {
            gl_FragColor = uColor;
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)

        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexShaderCode)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentShaderCode)
        programId = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vShader)
            GLES20.glAttachShader(prog, fShader)
            GLES20.glLinkProgram(prog)
        }

        aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        uMvpMatrixLoc = GLES20.glGetUniformLocation(programId, "uMVPMatrix")
        uColorLoc = GLES20.glGetUniformLocation(programId, "uColor")
        uPointSizeLoc = GLES20.glGetUniformLocation(programId, "uPointSize")

        buildGeodesicPolyhedronBuffers()
        buildOrbitalRingBuffer()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val ratio = if (height > 0) width.toFloat() / height.toFloat() else 1f
        Matrix.perspectiveM(projectionMatrix, 0, 42f, ratio, 1f, 20f)
        Matrix.setLookAtM(viewMatrix, 0, 0f, 0f, 4.2f, 0f, 0f, 0f, 0f, 1f, 0f)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (isPowerSaveThrottled) {
            runCatching { Thread.sleep(45L) }
        }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(programId)

        val elapsedSec = (System.nanoTime() - startTimeNs) / 1_000_000_000f
        val speedFactor = when (coreState) {
            JarvisCoreState.STANDBY -> 24f
            JarvisCoreState.LISTENING -> 58f
            JarvisCoreState.THINKING -> 92f
            JarvisCoreState.SPEAKING -> 66f
            JarvisCoreState.CONFIRMATION -> 45f
            JarvisCoreState.OFFLINE_OR_ERROR -> 20f
        }

        val rmsBoost = 1f + audioLevel.coerceIn(0f, 1f) * 0.34f
        val pulse = (1f + 0.06f * sin(elapsedSec * 3.5f)) * rmsBoost

        val (r, g, b) = when (coreState) {
            JarvisCoreState.STANDBY -> Triple(0.0f, 0.90f, 1.0f)       // Arc Cyan
            JarvisCoreState.LISTENING -> Triple(0.15f, 0.96f, 1.0f)    // Electric Cyan-White
            JarvisCoreState.THINKING -> Triple(0.88f, 0.35f, 0.98f)    // Neural Purple
            JarvisCoreState.SPEAKING -> Triple(0.0f, 0.92f, 0.48f)     // Emerald Voice
            JarvisCoreState.CONFIRMATION -> Triple(1.0f, 0.72f, 0.0f)  // Stark Amber
            JarvisCoreState.OFFLINE_OR_ERROR -> Triple(1.0f, 0.18f, 0.32f) // Crimson Alert
        }

        // 1. Draw Inner 3D Geodesic Icosphere Wireframe + Glowing Vertex Nodes
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.rotateM(modelMatrix, 0, elapsedSec * speedFactor, 0.35f, 1.0f, 0.2f)
        Matrix.scaleM(modelMatrix, 0, pulse, pulse, pulse)
        Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, tempMatrix, 0)

        GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 3, GLES20.GL_FLOAT, false, 12, icosphereVertexBuffer)

        GLES20.glLineWidth(2.8f)
        GLES20.glUniform4f(uColorLoc, r, g, b, 0.78f)
        GLES20.glDrawElements(
            GLES20.GL_LINES,
            icosphereIndexCount,
            GLES20.GL_UNSIGNED_SHORT,
            icosphereIndexBuffer
        )

        GLES20.glUniform1f(uPointSizeLoc, 7.5f)
        GLES20.glUniform4f(uColorLoc, 0.92f, 0.98f, 1.0f, 0.95f)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, icosphereVertexCount)

        // 2. Draw Counter-Rotating Inner Tesseract Core
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.rotateM(modelMatrix, 0, -elapsedSec * speedFactor * 1.35f, 0.8f, 0.3f, 0.5f)
        val innerScale = pulse * 0.54f
        Matrix.scaleM(modelMatrix, 0, innerScale, innerScale, innerScale)
        Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, tempMatrix, 0)
        GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform4f(uColorLoc, 1.0f, 0.75f, 0.1f, 0.65f)
        GLES20.glDrawElements(
            GLES20.GL_LINES,
            icosphereIndexCount,
            GLES20.GL_UNSIGNED_SHORT,
            icosphereIndexBuffer
        )

        // 3. Draw 3D Gyroscope Orbital Rings
        GLES20.glVertexAttribPointer(aPositionLoc, 3, GLES20.GL_FLOAT, false, 12, outerRingVertexBuffer)
        for (ringIdx in 0..1) {
            Matrix.setIdentityM(modelMatrix, 0)
            val tilt = if (ringIdx == 0) 62f else -54f
            Matrix.rotateM(modelMatrix, 0, tilt, 1f, 0.2f, 0f)
            Matrix.rotateM(
                modelMatrix,
                0,
                elapsedSec * speedFactor * (if (ringIdx == 0) 0.9f else -1.15f),
                0f,
                0f,
                1f
            )
            val rScale = if (ringIdx == 0) 1.32f else 1.48f
            Matrix.scaleM(modelMatrix, 0, rScale, rScale, rScale)
            Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, tempMatrix, 0)
            GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform4f(uColorLoc, r, g, b, if (ringIdx == 0) 0.52f else 0.36f)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, outerRingVertexCount)
        }

        GLES20.glDisableVertexAttribArray(aPositionLoc)
    }

    private fun buildGeodesicPolyhedronBuffers() {
        val t = (1.0f + sqrt(5.0f)) / 2.0f
        val rawVerts = arrayOf(
            floatArrayOf(-1f, t, 0f), floatArrayOf(1f, t, 0f), floatArrayOf(-1f, -t, 0f), floatArrayOf(1f, -t, 0f),
            floatArrayOf(0f, -1f, t), floatArrayOf(0f, 1f, t), floatArrayOf(0f, -1f, -t), floatArrayOf(0f, 1f, -t),
            floatArrayOf(t, 0f, -1f), floatArrayOf(t, 0f, 1f), floatArrayOf(-t, 0f, -1f), floatArrayOf(-t, 0f, 1f),
            // Inner octahedron vertices
            floatArrayOf(0f, 1.15f, 0f), floatArrayOf(0f, -1.15f, 0f),
            floatArrayOf(1.15f, 0f, 0f), floatArrayOf(-1.15f, 0f, 0f),
            floatArrayOf(0f, 0f, 1.15f), floatArrayOf(0f, 0f, -1.15f)
        )

        val normVerts = FloatArray(rawVerts.size * 3)
        rawVerts.forEachIndexed { idx, v ->
            val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(0.001f)
            val radius = if (idx < 12) 0.95f else 0.58f
            normVerts[idx * 3] = (v[0] / len) * radius
            normVerts[idx * 3 + 1] = (v[1] / len) * radius
            normVerts[idx * 3 + 2] = (v[2] / len) * radius
        }
        icosphereVertexCount = rawVerts.size

        val edges = shortArrayOf(
            0, 11, 0, 5, 0, 1, 0, 7, 0, 10,
            1, 5, 5, 11, 11, 10, 10, 7, 7, 1,
            3, 9, 3, 4, 3, 2, 3, 6, 3, 8,
            4, 9, 2, 4, 6, 2, 8, 6, 9, 8,
            4, 5, 2, 11, 6, 10, 8, 7, 9, 1,
            5, 9, 4, 11, 2, 10, 6, 7, 8, 1,
            // Inner core struts
            12, 14, 12, 15, 12, 16, 12, 17,
            13, 14, 13, 15, 13, 16, 13, 17,
            14, 16, 16, 15, 15, 17, 17, 14,
            0, 12, 3, 13, 9, 14, 11, 15, 5, 16, 7, 17
        )
        icosphereIndexCount = edges.size

        icosphereVertexBuffer = ByteBuffer.allocateDirect(normVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(normVerts)
                position(0)
            }

        icosphereIndexBuffer = ByteBuffer.allocateDirect(edges.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(edges)
                position(0)
            }
    }

    private fun buildOrbitalRingBuffer() {
        val segments = 48
        outerRingVertexCount = segments
        val ringCoords = FloatArray(segments * 3)
        for (i in 0 until segments) {
            val angle = (2.0 * Math.PI * i) / segments
            ringCoords[i * 3] = cos(angle).toFloat()
            ringCoords[i * 3 + 1] = sin(angle).toFloat()
            ringCoords[i * 3 + 2] = 0f
        }
        outerRingVertexBuffer = ByteBuffer.allocateDirect(ringCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(ringCoords)
                position(0)
            }
    }

    private fun compileShader(type: Int, code: String): Int {
        return GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
        }
    }
}

@Composable
fun JarvisOpenGLCoreView(
    coreState: JarvisCoreState,
    audioLevel: Float,
    isPowerSaveThrottled: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember { JarvisGLCoreRenderer() }

    SideEffect {
        renderer.coreState = coreState
        renderer.audioLevel = audioLevel
        renderer.isPowerSaveThrottled = isPowerSaveThrottled
    }

    val glView = remember(context) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            setZOrderOnTop(false)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(glView) {
        glView.onResume()
        onDispose {
            glView.onPause()
        }
    }

    AndroidView(
        factory = { glView },
        modifier = modifier
    )
}
