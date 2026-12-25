package com.trackin.app.gl

import android.content.res.AssetManager
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.util.Log

class Program(assets: AssetManager, vert: String, frag: String, private val define: String? = null) {
    val id = glCreateProgram()
    private val loc = HashMap<String, Int>()

    init {
        val s = listOf(GL_VERTEX_SHADER to vert, GL_FRAGMENT_SHADER to frag).map { (type, name) ->
            var src = assets.open("shaders/$name").bufferedReader().use { it.readText() }
            if (define != null && type == GL_FRAGMENT_SHADER) src = src.replaceFirst("\n", "\n#define $define\n")
            glCreateShader(type).also {
                glShaderSource(it, src); glCompileShader(it)
                val ok = IntArray(1); glGetShaderiv(it, GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { "$name: ${glGetShaderInfoLog(it)}" }
                glAttachShader(id, it)
            }
        }
        glLinkProgram(id)
        val ok = IntArray(1); glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "$frag: ${glGetProgramInfoLog(id)}" }
        s.forEach { glDeleteShader(it) }
    }

    fun use() = glUseProgram(id)
    fun u(n: String) = loc.getOrPut(n) { glGetUniformLocation(id, n) }
    fun i(n: String, v: Int) = glUniform1i(u(n), v)
    fun f(n: String, x: Float) = glUniform1f(u(n), x)
    fun f(n: String, x: Float, y: Float) = glUniform2f(u(n), x, y)
    fun f(n: String, x: Float, y: Float, z: Float) = glUniform3f(u(n), x, y, z)
    fun f(n: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(u(n), x, y, z, w)
    fun tex(n: String, unit: Int, tex: Int, target: Int = GL_TEXTURE_2D) {
        glActiveTexture(GL_TEXTURE0 + unit); glBindTexture(target, tex); glUniform1i(u(n), unit)
    }
}

class Target(val w: Int, val h: Int, format: Int) {
    val tex: Int
    val fbo: Int
    val ok: Boolean

    init {
        val a = IntArray(1)
        glGenTextures(1, a, 0); tex = a[0]
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexStorage2D(GL_TEXTURE_2D, 1, format, w, h)
        params(GL_TEXTURE_2D, GL_LINEAR, GL_CLAMP_TO_EDGE)
        glGenFramebuffers(1, a, 0); fbo = a[0]
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        ok = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE
        if (!ok) Log.w("Gl", "target $w x $h format $format not renderable")
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    /** Bind for a full overwrite: the old content is discarded so tile GPUs do not load it. */
    fun begin() {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo); glViewport(0, 0, w, h)
        glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, ATT, 0)
    }

    fun delete() { glDeleteFramebuffers(1, intArrayOf(fbo), 0); glDeleteTextures(1, intArrayOf(tex), 0) }

    private companion object { val ATT = intArrayOf(GL_COLOR_ATTACHMENT0) }
}

fun params(target: Int, filter: Int, wrap: Int) {
    glTexParameteri(target, GL_TEXTURE_MIN_FILTER, filter); glTexParameteri(target, GL_TEXTURE_MAG_FILTER, filter)
    glTexParameteri(target, GL_TEXTURE_WRAP_S, wrap); glTexParameteri(target, GL_TEXTURE_WRAP_T, wrap)
}

fun oesTexture(): Int {
    val a = IntArray(1); glGenTextures(1, a, 0)
    glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, a[0]); params(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL_LINEAR, GL_CLAMP_TO_EDGE)
    return a[0]
}

fun fullScreen() = glDrawArrays(GL_TRIANGLES, 0, 3)
