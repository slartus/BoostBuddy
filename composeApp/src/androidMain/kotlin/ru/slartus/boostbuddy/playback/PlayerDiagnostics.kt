package ru.slartus.boostbuddy.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import io.github.aakira.napier.Napier
import java.io.IOException

@OptIn(UnstableApi::class)
internal object LoadDiagnosticsListener : AnalyticsListener {
    override fun onLoadStarted(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        retryCount: Int
    ) {
        Napier.d(tag = LOG_TAG) {
            "load start dataType=${mediaLoadData.dataType} retry=$retryCount uri=${loadEventInfo.uri}"
        }
    }

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean
    ) {
        val httpEx = error as? HttpDataSource.InvalidResponseCodeException
        Napier.e(tag = LOG_TAG) {
            buildString {
                append("load error dataType=").append(mediaLoadData.dataType)
                append(" uri=").append(loadEventInfo.uri)
                if (httpEx != null) {
                    append(" status=").append(httpEx.responseCode)
                    append(" headers=").append(httpEx.headerFields)
                } else {
                    append(" exception=").append(error.javaClass.simpleName)
                    append(" msg=").append(error.message)
                }
                append(" canceled=").append(wasCanceled)
            }
        }
    }
}

@OptIn(UnstableApi::class)
internal fun loggingHttpFactory(): DataSource.Factory {
    val delegate = DefaultHttpDataSource.Factory()
    return DataSource.Factory {
        val source = delegate.createDataSource()
        LoggingHttpDataSource(source)
    }
}

@OptIn(UnstableApi::class)
private class LoggingHttpDataSource(
    private val delegate: HttpDataSource,
) : HttpDataSource by delegate {
    override fun open(dataSpec: DataSpec): Long {
        Napier.d(tag = LOG_TAG) {
            "http open uri=${dataSpec.uri} range=${dataSpec.position}-${dataSpec.length} reqHeaders=${dataSpec.httpRequestHeaders}"
        }
        return try {
            val len = delegate.open(dataSpec)
            Napier.d(tag = LOG_TAG) {
                "http opened uri=${dataSpec.uri} contentLen=$len respHeaders=${delegate.responseHeaders}"
            }
            len
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            Napier.e(tag = LOG_TAG) {
                "http fail uri=${dataSpec.uri} status=${e.responseCode} respHeaders=${e.headerFields}"
            }
            throw e
        }
    }
}

private const val LOG_TAG = "VideoPlayer"
