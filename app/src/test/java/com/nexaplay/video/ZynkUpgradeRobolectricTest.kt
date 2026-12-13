package com.nexaplay.video

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.nexaplay.video.data.CachedVideoEntity
import com.nexaplay.video.data.ZynkDatabase
import com.nexaplay.video.data.ZynkMediaRepository
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZynkUpgradeRobolectricTest {

    @Test
    fun roomRepository_preventsHashCodeCollisionsAndPersistsLibraryHistoryBookmarks() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = ZynkDatabase.createInMemory(ctx)
        val prefs = ctx.getSharedPreferences("zynk_room_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val repo = ZynkMediaRepository.createForTests(ctx, db, prefs)
        repo.ensureHydratedBlocking()

        // "Aa" and "BB" famously share the same Java String.hashCode() (2112)
        val pathA = "/storage/emulated/0/Movies/Aa"
        val pathB = "/storage/emulated/0/Movies/BB"
        assertEquals(pathA.hashCode(), pathB.hashCode())

        repo.savePosition(pathA, 42_000L)
        repo.savePosition(pathB, 99_500L)
        repo.addBookmark(pathA, 15_000L, "Scene One")
        repo.addHistory(pathA, "Aa")
        repo.addHistory(pathB, "BB")
        repo.replaceCachedVideos(
            listOf(
                CachedVideoEntity(
                    path = pathA,
                    title = "Aa",
                    folderName = "Movies",
                    duration = 120_000L,
                    size = 10_000_000L
                ),
                CachedVideoEntity(
                    path = pathB,
                    title = "BB",
                    folderName = "Movies",
                    duration = 240_000L,
                    size = 20_000_000L
                )
            )
        )
        repo.flushPendingForTests()

        assertEquals(42_000L, repo.getPosition(pathA))
        assertEquals(99_500L, repo.getPosition(pathB))
        assertEquals(1, repo.getBookmarks(pathA).size)
        assertEquals(0, repo.getBookmarks(pathB).size)
        assertEquals(listOf(pathB, pathA), repo.getHistoryPaths().toList())
        assertEquals(2, repo.getCachedVideosBlocking().size)

        db.close()
    }

    @Test
    fun thumbnailCache_scalesProportionallyAndEvictsOldestDiskEntries() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val landscape = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        val scaledLand = ThumbnailCache.scaleProportionally(landscape, ThumbnailCache.MAX_THUMB_DIM_PX)
        assertEquals(320, scaledLand.width)
        assertEquals(180, scaledLand.height)

        val portrait = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        val scaledPort = ThumbnailCache.scaleProportionally(portrait, ThumbnailCache.MAX_THUMB_DIM_PX)
        assertEquals(180, scaledPort.width)
        assertEquals(320, scaledPort.height)

        val k1 = ThumbnailCache.buildCacheKey("/a/video1.mp4", 1024L, 100L)
        val k2 = ThumbnailCache.buildCacheKey("/a/video2.mp4", 1024L, 100L)
        assertNotEquals(k1, k2)

        val tmpDir = kotlin.io.path.createTempDirectory("zynk_thumb_lru").toFile()
        try {
            val fOld = File(tmpDir, "old.jpg").apply {
                writeBytes(ByteArray(1200))
                setLastModified(1_000L)
            }
            val fNew = File(tmpDir, "new.jpg").apply {
                writeBytes(ByteArray(1200))
                setLastModified(5_000L)
            }
            ThumbnailCache.trimDiskCacheIfNeeded(tmpDir, 1500L)
            assertFalse(fOld.exists())
            assertTrue(fNew.exists())
        } finally {
            tmpDir.deleteRecursively()
        }

        // Smoke-check round-trip disk write/read on context cacheDir
        ThumbnailCache.putToDiskSync(ctx, k1, scaledLand)
        val decoded = ThumbnailCache.getFromDisk(ctx, k1)
        assertNotNull(decoded)
        ThumbnailCache.clearDiskCache(ctx)
    }

    @Test
    fun vaultCipherDataSource_streamsAndSeeksAcrossHeaderCtrAndGcmWithoutTempFiles() {
        val tmpDir = kotlin.io.path.createTempDirectory("zynk_vault_stream").toFile()
        try {
            val payload = ByteArray(100_000)
            SecureRandom().nextBytes(payload)

            // 1. HeaderSplitReader
            val headerLen = 4096
            val hdr = payload.copyOfRange(0, headerLen)
            val tailFile = File(tmpDir, "split.dat")
            FileOutputStream(tailFile).use { fos ->
                fos.write(ByteArray(128) { 0x5A }) // leading encrypted header blob
                fos.write(payload, headerLen, payload.size - headerLen)
            }
            val splitReader = VaultCipherDataSource.HeaderSplitReader(
                hdr, tailFile, 128L, (payload.size - headerLen).toLong()
            )
            assertEquals(payload.size.toLong(), splitReader.length())
            val crossBoundary = ByteArray(1024)
            val n1 = splitReader.readAt(3584L, crossBoundary, 0, crossBoundary.size)
            assertEquals(1024, n1)
            assertArrayEquals(payload.copyOfRange(3584, 3584 + 1024), crossBoundary)
            assertArrayEquals(payload, VaultCipherDataSource.readAllBytesForTest(splitReader))
            splitReader.close()

            // 2. CtrStreamReader
            val kg = KeyGenerator.getInstance("AES").apply { init(256) }
            val aesKey: SecretKey = kg.generateKey()
            val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val ctrCipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, aesKey, IvParameterSpec(iv))
            }
            val ctrEncrypted = ctrCipher.doFinal(payload)
            val ctrFile = File(tmpDir, "ctr.nexa")
            FileOutputStream(ctrFile).use { fos ->
                fos.write(byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte()))
                fos.write(iv)
                fos.write(ctrEncrypted)
            }
            val ctrReader = VaultCipherDataSource.CtrStreamReader(ctrFile, aesKey, iv)
            assertEquals(payload.size.toLong(), ctrReader.length())
            val ctrSeekSlice = ByteArray(777)
            val n2 = ctrReader.readAt(12_347L, ctrSeekSlice, 0, ctrSeekSlice.size)
            assertEquals(777, n2)
            assertArrayEquals(payload.copyOfRange(12_347, 12_347 + 777), ctrSeekSlice)
            assertArrayEquals(payload, VaultCipherDataSource.readAllBytesForTest(ctrReader))
            ctrReader.close()

            // 3. ChunkedGcmReader
            val gcmFile = File(tmpDir, "v3.nexa")
            DataOutputStream(FileOutputStream(gcmFile)).use { dos ->
                dos.write(byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'V'.code.toByte(), '3'.code.toByte()))
                var off = 0
                val chunkSz = 32_768
                while (off < payload.size) {
                    val len = minOf(chunkSz, payload.size - off)
                    val gcmCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                        init(Cipher.ENCRYPT_MODE, aesKey)
                    }
                    val gcmIv = gcmCipher.iv
                    val enc = gcmCipher.doFinal(payload, off, len)
                    dos.writeByte(gcmIv.size)
                    dos.write(gcmIv)
                    dos.writeInt(enc.size)
                    dos.write(enc)
                    off += len
                }
            }
            val gcmReader = VaultCipherDataSource.ChunkedGcmReader(gcmFile, aesKey)
            assertEquals(payload.size.toLong(), gcmReader.length())
            val gcmCross = ByteArray(2048)
            val n3 = gcmReader.readAt(32_000L, gcmCross, 0, gcmCross.size)
            assertEquals(2048, n3)
            assertArrayEquals(payload.copyOfRange(32_000, 32_000 + 2048), gcmCross)
            assertArrayEquals(payload, VaultCipherDataSource.readAllBytesForTest(gcmReader))
            gcmReader.close()

            assertEquals("Downloads", VaultManager.resolveVaultFolderName("", "/storage/emulated/0/Downloads/clip.mp4"))
            assertEquals("PrivateClips", VaultManager.resolveVaultFolderName("PrivateClips", "/storage/emulated/0/Downloads/clip.mp4"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun embeddedSubtitleExtractor_cachesExtractedTracksAndEmptyMarkersOnDisk() {
        val cacheDir = kotlin.io.path.createTempDirectory("zynk_sub_cache").toFile()
        try {
            val key = EmbeddedSubtitleExtractor.buildCacheKey("/movies/demo.mkv", 55_000L, 123_456L)
            val file = EmbeddedSubtitleExtractor.cacheFileForKey(cacheDir, key)

            val track = EmbeddedSubtitleExtractor.ExtractedTrack(0, 3).apply {
                language = "en"
                label = "English"
                mimeType = "application/x-subrip"
                addCue(SubtitleCueParser.Cue(1_000L, 3_000L, "Hello Zynk"))
            }
            assertTrue(EmbeddedSubtitleExtractor.writeCacheFile(file, listOf(track)))
            val loaded = EmbeddedSubtitleExtractor.readCacheFile(file)
            assertNotNull(loaded)
            assertEquals(1, loaded!!.size)
            assertEquals("Hello Zynk", loaded[0].findActiveText(2_000L))

            val emptyFile = EmbeddedSubtitleExtractor.cacheFileForKey(cacheDir, key + "_empty")
            assertTrue(EmbeddedSubtitleExtractor.writeCacheFile(emptyFile, emptyList()))
            val loadedEmpty = EmbeddedSubtitleExtractor.readCacheFile(emptyFile)
            assertNotNull(loadedEmpty)
            assertTrue(loadedEmpty!!.isEmpty())

            file.setLastModified(1_000L)
            emptyFile.setLastModified(5_000L)
            EmbeddedSubtitleExtractor.trimCacheIfNeeded(cacheDir, emptyFile.length())
            assertFalse(file.exists())
            assertTrue(emptyFile.exists())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun playerTransformHelper_selectsSurfaceViewOnlyWhenUnrotatedAndUnmirrored() {
        assertTrue(PlayerTransformHelper.shouldUseExoSurfaceView(0, false))
        assertTrue(PlayerTransformHelper.shouldUseExoSurfaceView(360, false))
        assertFalse(PlayerTransformHelper.shouldUseExoSurfaceView(90, false))
        assertFalse(PlayerTransformHelper.shouldUseExoSurfaceView(0, true))

        val fit = PlayerTransformHelper.computeTargetSize(1080, 2400, 1920, 1080, 1.0f, 0)
        assertEquals(1080, fit[0])
        assertEquals(608, fit[1])
    }

    @Test
    fun playStoreComplianceAndLightModeSheetFixes_arePresentInManifestAndSources() {
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first { it.exists() }.readText()
        assertFalse(manifest.contains("MANAGE_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("requestLegacyExternalStorage"))
        assertFalse(manifest.contains("android.permission.INTERNET"))

        val srcFiles = listOf(
            File("src/main/java/com/nexaplay/video"),
            File("app/src/main/java/com/nexaplay/video")
        ).first { it.isDirectory }.walkTopDown().filter { it.isFile }.toList()

        for (f in srcFiles) {
            val content = f.readText()
            assertFalse("All Files Access ref in ${f.name}", content.contains("ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION"))
            assertFalse("isExternalStorageManager ref in ${f.name}", content.contains("isExternalStorageManager"))
        }

        val uiHelperSrc = srcFiles.first { it.name == "UiHelper.java" }.readText()
        assertTrue(uiHelperSrc.contains("showChoiceSheet("))
        assertTrue(uiHelperSrc.contains("applyTextColorRecursive("))

        val settingsSrc = srcFiles.first { it.name == "SettingsActivity.java" }.readText()
        assertTrue(settingsSrc.contains("UiHelper.showChoiceSheet("))

        val mainSrc = srcFiles.first { it.name == "MainActivity.java" }.readText()
        assertFalse(mainSrc.contains("0xFFF3F4F6"))
        assertTrue(mainSrc.contains("SortSheetHelper.show("))
    }
}
