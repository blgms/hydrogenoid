package org.hydrogenoid.core

import java.io.File
import java.util.zip.GZIPInputStream

internal object JdkProbe {
    fun exists(path: String): Boolean = File(path).exists()
    fun gzipClass(): String = GZIPInputStream::class.java.name
}
