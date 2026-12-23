package com.activetrainer.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** An Ogg Opus file's length: its last page's sample count, less the encoder's lead-in. */
internal fun oggMs(file: File): Long {
    val bytes = file.readBytes()
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val text = String(bytes, Charsets.ISO_8859_1)
    return (data.getLong(text.lastIndexOf("OggS") + 6) - data.getShort(text.indexOf("OpusHead") + 10)) / 48L
}
