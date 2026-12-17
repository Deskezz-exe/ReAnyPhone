package io.github.deskezz_exe.reanyphone.setup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import java.io.File

/** A file to download, with what it must be once it is complete. */
data class RemoteFile(val name: String, val size: Long, val sha256: String, val url: String)

/** The program inside Linux that runs a [SpeechModel]. */
enum class SpeechEngine { GigaAM, Whisper }

/**
 * Speech recognition models the user can download. Both are picked to be quick on a phone: GigaAM for
 * Russian and English, with punctuation; Whisper Base for the other languages.
 */
enum class SpeechModel(
    val id: String,
    val title: String,
    @StringRes val languages: Int,
    @DrawableRes val icon: Int,
    val engine: SpeechEngine,
    /** The model's folder inside Linux, in the user's home so that it outlives an update of Linux. */
    val guestDir: String,
    val files: List<RemoteFile>,
) {
    GigaAM(
        "gigaam-v4",
        "GigaAM",
        R.string.speech_gigaam_languages,
        R.drawable.model_gigaam,
        SpeechEngine.GigaAM,
        LinuxPaths.GUEST_GIGAAM_MODEL,
        listOf(
            gigaAm("encoder.int8.onnx", 240_077_125, "fb46dc31e87e4984dae9a2505dceb2cb9bf7b45dc12992dd09425dc0a773ce9d"),
            gigaAm("decoder.onnx", 4_600_143, "af4b2b18119edd8886f7f1707e425fdf6d33b04fecee10694946c097b75073d2"),
            gigaAm("joiner.onnx", 2_712_927, "5dd00da87105cefba92ee239a04d6e1fdb8b22c3e8240223aa435da732828aee"),
            gigaAm("tokens.txt", 9_982, "4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923"),
        ),
    ),
    Whisper(
        "whisper-base",
        "Whisper",
        R.string.speech_whisper_languages,
        R.drawable.model_whisper,
        SpeechEngine.Whisper,
        LinuxPaths.GUEST_WHISPER_MODELS,
        listOf(
            RemoteFile(
                "ggml-base.bin",
                147_951_465,
                "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe",
                "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.bin",
            ),
        ),
    ),
    ;

    val size: Long get() = files.sumOf { it.size }

    /** What the programs inside take: Whisper its model file, GigaAM the folder. */
    val guestPath: String get() = if (engine == SpeechEngine.Whisper) "$guestDir/${files.single().name}" else guestDir

    fun dir(paths: LinuxPaths) = File(paths.userHome, guestDir.removePrefix("${LinuxPaths.GUEST_HOME}/"))

    fun target(paths: LinuxPaths, file: RemoteFile) = File(dir(paths), file.name)

    /** Every file is there in full; their checksums were checked when they were downloaded. */
    fun isInstalled(paths: LinuxPaths) = files.all { target(paths, it).length() == it.size }

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }

        /** Model ids saved as one string, for preferences. */
        fun parse(ids: String?): Set<SpeechModel> =
            ids.orEmpty().split(',').mapNotNullTo(mutableSetOf()) { byId(it.trim()) }

        fun format(models: Set<SpeechModel>) = models.joinToString(",") { it.id }
    }
}

private fun gigaAm(name: String, size: Long, sha256: String) = RemoteFile(
    name,
    size,
    sha256,
    "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28/resolve/main/$name",
)
