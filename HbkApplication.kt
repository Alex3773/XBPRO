package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.data.repository.HbkRepository
import com.example.util.ImageCacheHelper
import com.example.util.NewYearIconCoordinator

/**
 * Custom Application class for HB Kalinkovichi.
 * Initializes Coil ImageLoader with GIF support, optimized caching,
 * and synchronizes seasonal launcher icon state on startup.
 */
class HbkApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        HbkRepository.ensureInitializedForWidgets(this)
        NewYearIconCoordinator.syncLauncherIcon(
            context = this,
            isNewYearActive = HbkRepository.isNewYearWidgetsActive()
        )
    }

    override fun newImageLoader(): ImageLoader {
        ImageCacheHelper.init(this)
        return ImageCacheHelper.getImageLoader(this)
    }
}
