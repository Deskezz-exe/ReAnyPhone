package io.github.deskezz_exe.reanyphone.setup

import androidx.annotation.StringRes
import io.github.deskezz_exe.reanyphone.R

/** Speech recognition models for whisper.cpp, as published at huggingface.co/ggerganov/whisper.cpp. */
enum class WhisperModel(
    val id: String,
    val title: String,
    @StringRes val quality: Int,
    val file: String,
    val size: Long,
    val sha256: String,
) {
    Tiny(
        "tiny", "Tiny", R.string.whisper_quality_tiny, "ggml-tiny.bin", 77_691_713,
        "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21",
    ),
    Base(
        "base", "Base", R.string.whisper_quality_base, "ggml-base.bin", 147_951_465,
        "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe",
    ),
    Small(
        "small", "Small", R.string.whisper_quality_small, "ggml-small.bin", 487_601_967,
        "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b",
    ),
    LargeTurbo(
        "large-v3-turbo-q5_0", "Large v3 Turbo", R.string.whisper_quality_large, "ggml-large-v3-turbo-q5_0.bin",
        574_041_195, "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
    ),
    ;

    val url get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$file"

    companion object {
        val Default = Small

        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}
