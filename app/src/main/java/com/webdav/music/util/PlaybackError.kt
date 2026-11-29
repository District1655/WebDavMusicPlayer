package com.webdav.music.util

import android.content.Context
import android.util.Log
import androidx.media3.common.PlaybackException
import com.webdav.music.R
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/**
 * 播放失败分类：把 ExoPlayer / Media3 的 PlaybackException 映射成用户能理解的原因，
 * 并输出脱敏诊断日志（不含密码、完整 URL、认证头），便于在低版本车机上定位问题。
 *
 * 分类覆盖：网络/TLS、HTTP 状态（401/403/404）、容器不支持、文件损坏、
 * 编码/解码器不支持、DRM，其余回退到原始异常信息。
 */
object PlaybackError {

    private const val TAG = "PlaybackError"

    /** 返回给用户看的简短原因（会被 play_failed 文案包裹） */
    fun describe(ctx: Context, error: PlaybackException, mediaId: String?): String {
        val category = categoryOf(ctx, error)
        val ext = extOf(mediaId)
        // 编码/容器类错误带上扩展名，帮助判断是哪类文件不兼容
        val detail = when (error.errorCode) {
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
                if (ext.isNotEmpty()) "$category（$ext）" else category
            else -> category
        }
        return detail
    }

    /** 输出脱敏诊断日志：错误码名称 + 异常链类型 + 扩展名 */
    fun logDiagnostic(error: PlaybackException, mediaId: String?) {
        val chain = buildString {
            var t: Throwable? = error
            while (t != null) {
                if (isNotEmpty()) append(" <- ")
                append(t.javaClass.simpleName)
                t = t.cause
            }
        }
        Log.w(TAG, "play failed code=${error.errorCodeName} chain=$chain ext=${extOf(mediaId)}")
    }

    private fun categoryOf(ctx: Context, error: PlaybackException): String {
        val code = error.errorCode
        return when (code) {
            // 网络层
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                ctx.getString(R.string.play_error_network)
            // 明文流量被系统拒绝（targetSdk >= 28 默认禁明文，但本应用 network_security_config 已放行；
            // 若仍出现，多半是低版本系统或厂商 ROM 的限制）
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
                ctx.getString(R.string.play_error_cleartext)
            // HTTP 访问失败：401/403/404/状态码异常
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                ctx.getString(R.string.play_error_http)
            // 容器/解析
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                ctx.getString(R.string.play_error_container_unsupported)
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                ctx.getString(R.string.play_error_file_corrupt)
            // 解码/编码
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                ctx.getString(R.string.play_error_codec_unsupported)
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
                ctx.getString(R.string.play_error_decoder_failed)
            // DRM（按错误码名称前缀判断，避免依赖各版本常量是否连续）
            else -> if (error.errorCodeName.startsWith("ERROR_CODE_DRM"))
                ctx.getString(R.string.play_error_drm)
            else fallbackCategory(ctx, error)
        }
    }

    /** 未命中具体错误码时，按异常链类型兜底判断网络/TLS，否则给原始 message */
    private fun fallbackCategory(ctx: Context, error: PlaybackException): String {
        var t: Throwable? = error
        while (t != null) {
            when (t) {
                is SSLException, is CertificateException ->
                    return ctx.getString(R.string.play_error_ssl)
                is IOException -> {
                    // IO 异常但错误码未细化：多半是连接/读取问题
                    return ctx.getString(R.string.play_error_network)
                }
            }
            t = t.cause
        }
        val raw = error.cause?.message ?: error.message
        return ctx.getString(R.string.play_error_unknown, raw ?: "未知错误")
    }

    /** 从 mediaId（曲目路径）取小写扩展名，仅用于诊断，不记录完整路径 */
    private fun extOf(mediaId: String?): String {
        if (mediaId.isNullOrEmpty()) return ""
        val dot = mediaId.lastIndexOf('.')
        if (dot < 0 || dot == mediaId.length - 1) return ""
        return mediaId.substring(dot + 1).lowercase()
    }
}
