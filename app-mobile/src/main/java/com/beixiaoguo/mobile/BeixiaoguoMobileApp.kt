package com.beixiaoguo.mobile

import android.app.Application
import android.os.Build
import coil.EventListener
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.decode.ImageDecoderDecoder
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.beixiaoguo.player.PlaybackDiagnostics

class BeixiaoguoMobileApp : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                }
            }
            .eventListener(object : EventListener {
                override fun onStart(request: ImageRequest) {
                    PlaybackDiagnostics.onImageStart(request.data?.toString().orEmpty())
                }

                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    val source = when (result.dataSource) {
                        DataSource.MEMORY_CACHE, DataSource.MEMORY -> "memory"
                        DataSource.DISK -> "disk"
                        DataSource.NETWORK -> "network"
                    }
                    PlaybackDiagnostics.onImageSuccess(request.data?.toString().orEmpty(), source)
                }

                override fun onError(request: ImageRequest, result: ErrorResult) {
                    PlaybackDiagnostics.onImageError(
                        request.data?.toString().orEmpty(),
                        result.throwable
                    )
                }

                override fun onCancel(request: ImageRequest) {
                    PlaybackDiagnostics.onImageCancel()
                }
            })
            .build()
}
