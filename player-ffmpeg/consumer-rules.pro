# FFmpeg 扩展（官方 decoder_ffmpeg 的消费者规则）
# JNI 按名字找 native 方法，名称不能被混淆
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.** {
    native <methods>;
}

# 这个方法由 native 回调
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    private java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}

# DefaultRenderersFactory 用字符串反射实例化这个类
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer { *; }
