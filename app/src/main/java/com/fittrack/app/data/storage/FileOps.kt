package com.fittrack.app.data.storage

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * The only seam through which the storage layer touches the file system. Production uses
 * [JvmFileOps]; tests wrap it to inject failures at exact steps (no failure-injection code
 * exists in production classes). All methods are blocking and throw [IOException].
 */
interface FileOps {
    /** Whole file content, or `null` if the file does not exist. */
    fun readBytes(file: File): ByteArray?

    fun exists(file: File): Boolean

    /** Creates or truncates [file], writes [bytes] and forces them to the storage device. */
    fun writeSynced(file: File, bytes: ByteArray)

    /** Copies [source] to a NEW file [target] (fails if it exists) and forces it to the device. */
    fun copySynced(source: File, target: File)

    /**
     * Renames [source] over [target] atomically. Implementations must never fall back to a
     * non-atomic copy/delete: if the platform cannot do it, throw.
     */
    fun moveAtomic(source: File, target: File)

    /** Deletes [file]; returns whether it existed. */
    fun delete(file: File): Boolean

    /** Best-effort flush of the directory entry. Returns false if unsupported; never throws for that. */
    fun syncDirectory(dir: File): Boolean

    fun createDirectories(dir: File)
}

class JvmFileOps : FileOps {

    override fun readBytes(file: File): ByteArray? = try {
        Files.readAllBytes(file.toPath())
    } catch (_: NoSuchFileException) {
        null
    }

    override fun exists(file: File): Boolean = Files.exists(file.toPath())

    override fun writeSynced(file: File, bytes: ByteArray) {
        FileChannel.open(
            file.toPath(),
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
        ).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }

    override fun copySynced(source: File, target: File) {
        val bytes = Files.readAllBytes(source.toPath())
        FileChannel.open(
            target.toPath(),
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE,
        ).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }

    override fun moveAtomic(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            // Deliberately no fallback to copy+delete: that would expose partial content.
            throw IOException("Atomic move not supported by this file system", e)
        }
    }

    override fun delete(file: File): Boolean = Files.deleteIfExists(file.toPath())

    override fun syncDirectory(dir: File): Boolean = try {
        FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        true
    } catch (_: IOException) {
        false // e.g. Windows cannot open directories; durability of the rename is then best-effort
    } catch (_: UnsupportedOperationException) {
        false
    }

    override fun createDirectories(dir: File) {
        Files.createDirectories(dir.toPath())
    }
}
