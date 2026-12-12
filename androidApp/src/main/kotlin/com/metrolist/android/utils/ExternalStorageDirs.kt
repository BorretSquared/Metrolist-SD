/**
 * Metrolist SD Fork - External (microSD) storage directory resolver.
 * Uses Android's unrooted multi-volume APIs (getExternalFilesDirs / getExternalCacheDirs)
 * to prefer a mounted removable SD card over internal storage, falling back safely to
 * internal storage if no SD card is mounted.
 */

package com.metrolist.android.utils

import android.content.Context
import android.os.Environment
import java.io.File

internal object ExternalStorageDirs {
    fun filesDir(context: Context): File =
        selectRemovableVolume(context.getExternalFilesDirs(null)) ?: context.filesDir

    fun cacheDir(context: Context): File =
        selectRemovableVolume(context.getExternalCacheDirs()) ?: context.cacheDir

    @Suppress("DEPRECATION")
    fun mediaDir(context: Context): File? =
        selectRemovableVolume(context.externalMediaDirs)

    private fun selectRemovableVolume(dirs: Array<File?>?): File? {
        if (dirs.isNullOrEmpty() || dirs.size < 2) return null
        val candidates =
            dirs
                .drop(1)
                .filterNotNull()
                .filter { dir ->
                    runCatching {
                        Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
                    }.getOrDefault(false)
                }
        val removable =
            candidates.firstOrNull { dir ->
                runCatching { Environment.isExternalStorageRemovable(dir) }.getOrDefault(false)
            } ?: candidates.firstOrNull()
        return removable?.takeIf { it.exists() || it.mkdirs() }
    }
}
