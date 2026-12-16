package com.sinjunyoung.omega.core

import java.io.Closeable
import java.io.File

interface SavedState : Closeable {
    fun writeTo(file: File): Boolean
}
