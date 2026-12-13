package com.solstice.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class AriaIdentityPackState(
    val isInstalled: Boolean = false,
    val avatarFilePath: String = "",
    val idleListeningVideo: String = "",
    val idleNightVideo: String = "",
    val playfulVideo: String = "",
    val talkingVideo: String = "",
    val ringingVideo: String = "",
    val voiceModelPath: String = "",
    val voiceConfigPath: String = "",
    val videoCount: Int = 0,
    val sceneCount: Int = 0,
    val totalSizeMb: Float = 0f
) {
    val hasVoiceModel: Boolean get() = voiceModelPath.isNotBlank() && File(voiceModelPath).exists()
    val hasVideos: Boolean get() = videoCount > 0
}

/**
 * One-time Importer & Local Cache Manager for the Colab-synthesized `aria_identity_pack_v1.zip`.
 * Once unpacked into `filesDir/aria_identity_pack/`, Aria's HD face, 5 looping video-call MP4s,
 * and offline ONNX voice files run 100% locally on-device with zero Colab dependency.
 */
object AriaIdentityPackManager {

    private const val PACK_DIR_NAME = "aria_identity_pack"

    fun packDir(context: Context): File = File(context.filesDir, PACK_DIR_NAME)

    fun loadState(context: Context): AriaIdentityPackState {
        val root = packDir(context)
        if (!root.exists()) return AriaIdentityPackState()

        val avatar = File(root, "images/avatar_hd.jpg").takeIf { it.exists() }?.absolutePath.orEmpty()
        val idleListen = File(root, "videos/idle_listening_warm.mp4").takeIf { it.exists() }?.absolutePath.orEmpty()
        val idleNight = File(root, "videos/idle_cozy_night.mp4").takeIf { it.exists() }?.absolutePath.orEmpty()
        val playful = File(root, "videos/idle_playful_laugh.mp4").takeIf { it.exists() }?.absolutePath.orEmpty()
        val talking = File(root, "videos/talking_warm.mp4").takeIf { it.exists() }?.absolutePath.orEmpty()
        val ringing = File(root, "videos/ringing_preview.mp4").takeIf { it.exists() }?.absolutePath.orEmpty()
        val voiceOnnx = File(root, "voice/en_US-amy-medium.onnx").takeIf { it.exists() }?.absolutePath.orEmpty()
        val voiceJson = File(root, "voice/en_US-amy-medium.onnx.json").takeIf { it.exists() }?.absolutePath.orEmpty()

        val imagesDir = File(root, "images")
        val videosDir = File(root, "videos")
        val sceneCount = imagesDir.listFiles()?.count { it.extension.lowercase() in setOf("png", "jpg", "jpeg") } ?: 0
        val videoCount = videosDir.listFiles()?.count { it.extension.lowercase() == "mp4" } ?: 0

        val totalBytes = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val installed = avatar.isNotBlank() || videoCount > 0 || voiceOnnx.isNotBlank()

        return AriaIdentityPackState(
            isInstalled = installed,
            avatarFilePath = avatar,
            idleListeningVideo = idleListen,
            idleNightVideo = idleNight,
            playfulVideo = playful,
            talkingVideo = talking,
            ringingVideo = ringing,
            voiceModelPath = voiceOnnx,
            voiceConfigPath = voiceJson,
            videoCount = videoCount,
            sceneCount = sceneCount,
            totalSizeMb = totalBytes / (1024f * 1024f)
        )
    }

    suspend fun importFromZipUri(context: Context, uri: Uri): Result<AriaIdentityPackState> = withContext(Dispatchers.IO) {
        runCatching {
            val root = packDir(context)
            if (root.exists()) root.deleteRecursively()
            root.mkdirs()
            val canonicalRoot = root.canonicalPath

            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open selected file.")

            input.use { raw ->
                ZipInputStream(raw).use { zis ->
                    var entry = zis.nextEntry
                    val buffer = ByteArray(16 * 1024)
                    while (entry != null) {
                        val cleanName = entry.name.removePrefix("/")
                        if (cleanName.isNotBlank() && !cleanName.contains("..")) {
                            val outFile = File(root, cleanName)
                            if (outFile.canonicalPath.startsWith(canonicalRoot)) {
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        var len: Int
                                        while (zis.read(buffer).also { len = it } > 0) {
                                            fos.write(buffer, 0, len)
                                        }
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            val loaded = loadState(context)
            if (!loaded.isInstalled) {
                error("Zip didn't contain Aria pack assets (expected images/, videos/, or voice/).")
            }
            loaded
        }
    }
}
