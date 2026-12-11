package com.fittrack.app.data.storage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fittrack.app.FitTrackApp
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@Serializable
data class AndroidProbe(val title: String, val count: Int = 0, val tags: List<String> = emptyList())

/**
 * Runs on the emulator/device against the real app-private storage (the app's own `fittrack`
 * directory), using dedicated probe file names that are removed afterwards.
 */
@RunWith(AndroidJUnit4::class)
class StorageAndroidTest {

    private lateinit var context: Context
    private lateinit var app: FitTrackApp
    private val spec = DocumentSpec(AndroidProbe.serializer())
    private val probeFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        app = context as FitTrackApp
    }

    @After
    fun tearDown() {
        probeFiles.forEach { file ->
            file.parentFile?.listFiles { f -> f.name.startsWith(file.name) }?.forEach { it.delete() }
        }
    }

    private fun probe(name: String): File = app.container.storagePaths.topLevel(name).also { probeFiles += it }

    @Test
    fun storageRootIsInsideAppPrivateInternalStorage() {
        val root = app.container.storagePaths.root.canonicalFile
        val filesDir = context.filesDir.canonicalFile
        assertEquals(File(filesDir, "fittrack").canonicalFile, root)
        assertTrue(root.path.startsWith(filesDir.path + File.separator))
        // Not external/shared storage.
        val external = Environment.getExternalStorageDirectory().canonicalPath
        assertFalse(root.path.startsWith(external))
        context.getExternalFilesDir(null)?.canonicalPath?.let { assertFalse(root.path.startsWith(it)) }
    }

    @Test
    fun requiredDirectoriesCanBeCreatedAndAreReusable() {
        val paths = app.container.storagePaths
        paths.ensureDirectories()
        paths.ensureDirectories()
        assertTrue(File(paths.root, "food_log").isDirectory)
        assertTrue(File(paths.root, "workout_log").isDirectory)
        assertTrue(paths.root.canWrite())
    }

    @Test
    fun atomicReplacementWorksOnAndroidFileSystem() {
        val paths = app.container.storagePaths.also { it.ensureDirectories() }
        val target = probe("m1_atomic_probe.json")
        val writer = AtomicFileWriter(JvmFileOps(), paths)
        writer.write(target, "one".toByteArray(), BackupPolicy.NONE)
        writer.write(target, "two".toByteArray(), BackupPolicy.PRESERVE_PREVIOUS)
        assertEquals("two", target.readText())
        assertEquals("one", paths.backupFileFor(target).readText())
        assertFalse(paths.tempFileFor(target).exists())
        // Directory sync is best effort; it must not throw on Android.
        JvmFileOps().syncDirectory(requireNotNull(target.parentFile))
    }

    @Test
    fun jsonRoundTripOnDeviceIncludingHindiAndNewStoreInstance() = runBlocking {
        app.container.storagePaths.ensureDirectories()
        val file = probe("m1_json_probe.json")
        val value = AndroidProbe("दाल चावल 🍛", 3, listOf("पनीर", "é"))
        val store = app.container.storage.store(file, spec)
        store.write(value)
        assertEquals(ReadResult.Loaded(value), store.read())
        val fresh = StorageEnvironment(app.container.storagePaths, app.container.dispatchers).store(file, spec)
        assertEquals(ReadResult.Loaded(value), fresh.read())
    }

    @Test
    fun dayShardedFilesWorkOnDevice() = runBlocking {
        val paths = app.container.storagePaths.also { it.ensureDirectories() }
        val file = paths.dayShard(DayShardKind.FOOD_LOG, LocalDate.of(2999, 1, 1)).also { probeFiles += it }
        val store = app.container.storage.store(file, spec)
        store.write(AndroidProbe("shard"))
        assertEquals("food_log/2999-01-01.json", paths.relativeName(file))
        assertEquals(ReadResult.Loaded(AndroidProbe("shard")), store.read())
    }

    @Test
    fun concurrentUpdatesDoNotLoseDataOnDevice() = runBlocking {
        app.container.storagePaths.ensureDirectories()
        val file = probe("m1_concurrency_probe.json")
        val env = app.container.storage
        val stores = List(4) { env.store(file, spec) }
        coroutineScope {
            (1..60).map { i ->
                async(Dispatchers.Default) {
                    stores[i % stores.size].update(initial = { AndroidProbe("c") }) { it.copy(count = it.count + 1) }
                }
            }.awaitAll()
        }
        assertEquals(60, (stores[0].read() as ReadResult.Loaded).value.count)
    }

    @Test
    fun corruptionRecoveryWorksOnDevice() = runBlocking {
        app.container.storagePaths.ensureDirectories()
        val file = probe("m1_recovery_probe.json")
        val store = app.container.storage.store(file, spec)
        store.write(AndroidProbe("v1"))
        store.write(AndroidProbe("v2"))
        file.writeText("{ broken")
        val fresh = StorageEnvironment(app.container.storagePaths, app.container.dispatchers).store(file, spec)
        val result = fresh.read() as ReadResult.Loaded
        assertEquals(AndroidProbe("v1"), result.value)
        assertNotNull(result.recovery)
        probeFiles += File(file.parentFile, requireNotNull(result.recovery).quarantinedAs.substringAfterLast('/'))
    }

    @Test
    fun noExternalStorageOrNetworkPermissionIsRequested() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertFalse(requested.toString(), Manifest.permission.READ_EXTERNAL_STORAGE in requested)
        assertFalse(requested.toString(), Manifest.permission.WRITE_EXTERNAL_STORAGE in requested)
        assertFalse(requested.toString(), "android.permission.MANAGE_EXTERNAL_STORAGE" in requested)
        assertFalse(requested.toString(), Manifest.permission.INTERNET in requested)
    }
}
