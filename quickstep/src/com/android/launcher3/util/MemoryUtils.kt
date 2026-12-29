/*
 * Copyright (C) 2024-2025 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.util

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import android.os.SystemClock
import android.os.UserHandle
import android.text.format.Formatter
import android.widget.Toast
import com.android.launcher3.R
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.THREAD_POOL_EXECUTOR

object MemoryUtils {
    private const val RECLAIM_SETTLE_MS = 500L

    @JvmStatic
    fun clearMemory(context: Context, keepPackages: Set<String>, onFinished: Runnable) {
        val appContext = context.applicationContext
        THREAD_POOL_EXECUTOR.execute {
            val am = appContext.getSystemService(ActivityManager::class.java)!!
            val homePackage = appContext.packageManager.getHomeActivities(ArrayList())?.packageName
            val freed =
                killCachedProcesses(
                    am,
                    appContext.userId,
                    keepPackages + setOfNotNull(homePackage),
                )
            SystemClock.sleep(RECLAIM_SETTLE_MS)
            val message = buildMessage(appContext, am, freed)
            MAIN_EXECUTOR.execute {
                onFinished.run()
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun killCachedProcesses(
        am: ActivityManager,
        userId: Int,
        keepPackages: Set<String>,
    ): Long {
        val targets =
            am.runningAppProcesses.orEmpty().filter { info ->
                info.importance >= RunningAppProcessInfo.IMPORTANCE_CACHED &&
                    UserHandle.getUserId(info.uid) == userId &&
                    info.pkgList.orEmpty().none { it in keepPackages }
            }
        if (targets.isEmpty()) return 0L

        val memory = am.getProcessMemoryInfo(targets.map { it.pid }.toIntArray())
        targets
            .flatMap { it.pkgList.orEmpty().asList() }
            .distinct()
            .forEach { am.killBackgroundProcesses(it) }

        val alive = am.runningAppProcesses.orEmpty().mapTo(HashSet()) { it.pid }
        var freedKb = 0L
        targets.forEachIndexed { i, info ->
            if (info.pid !in alive) freedKb += memory[i].totalPss
        }
        return freedKb * 1024
    }

    private fun buildMessage(context: Context, am: ActivityManager, freed: Long): String {
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val result =
            if (freed > 0) {
                context.getString(
                    R.string.memory_clear_freed,
                    Formatter.formatShortFileSize(context, freed),
                )
            } else {
                context.getString(R.string.memory_clear_optimal)
            }
        val usage =
            context.getString(
                R.string.memory_clear_usage,
                Formatter.formatShortFileSize(context, info.totalMem - info.availMem),
                Formatter.formatShortFileSize(context, info.totalMem),
            )
        return "$result\n$usage"
    }
}
