package io.github.silverbullet522.diica.download

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.silverbullet522.diica.AppGraph
import io.github.silverbullet522.diica.DOWNLOAD_CHANNEL
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.DownloadException
import io.github.silverbullet522.diica.ui.MainActivity
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Runs one download in a foreground service, mirroring progress to a notification. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private var lastNotified = 0L

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("准备下载…", 0, 0)

    override suspend fun doWork(): Result {
        val job = DownloadCenter.take(id) ?: return Result.failure()
        val tree = AppGraph.saveTree
        if (tree == null) {
            DownloadCenter.failed("保存位置不可用，请重新选择保存位置。")
            return Result.failure()
        }
        // Starting in the foreground can be refused while the app is in the background.
        runCatching { setForeground(foregroundInfo(job.label + "…", 0, 0)) }
        return try {
            val stats = withContext(Dispatchers.IO) {
                val root = SafFolder.saveRoot(applicationContext, tree)
                val progress: Progress = { message, done, total ->
                    DownloadCenter.progress(message, done, total)
                    updateNotification(message, done, total)
                }
                when (job) {
                    is DownloadJob.Packs -> AppGraph.downloader.downloadCollections(job.packs, root, progress)
                    is DownloadJob.Cards -> AppGraph.downloader.downloadSelectedItems(
                        job.pack, job.items, root, progress, job.context)
                }
            }
            notifyFinished(DownloadCenter.finished(stats))
            Result.success()
        } catch (e: CancellationException) {
            DownloadCenter.cancelled()
            throw e
        } catch (e: DownloadException) {
            DownloadCenter.failed(e.message ?: "未知错误")
            Result.failure()
        } catch (e: SecurityException) {
            AppGraph.saveTree = null
            DownloadCenter.failed("无法写入保存位置，请重新选择保存位置。")
            Result.failure()
        } catch (e: IOException) {
            DownloadCenter.failed(e.message ?: "无法写入文件。")
            Result.failure()
        } catch (e: IllegalArgumentException) {
            AppGraph.saveTree = null
            DownloadCenter.failed("保存位置不可用，请重新选择保存位置。")
            Result.failure()
        } catch (e: Throwable) {
            // Anything else still ends the run visibly instead of leaving it "in progress".
            DownloadCenter.failed("意外错误：${e.message ?: e.javaClass.simpleName}")
            Result.failure()
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        applicationContext, 0,
        Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)

    private fun progressNotification(text: String, done: Int, total: Int) =
        NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("DiiCa 图鉴下载")
            .setContentText(if (total > 0) "$text（$done/$total）" else text)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .addAction(0, "取消", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()

    private fun foregroundInfo(text: String, done: Int, total: Int): ForegroundInfo {
        val notification = progressNotification(text, done, total)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    private fun canNotify() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    private fun updateNotification(text: String, done: Int, total: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotified < 500 || !canNotify()) return
        lastNotified = now
        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(PROGRESS_ID, progressNotification(text, done, total))
        }
    }

    private fun notifyFinished(summary: String) {
        if (!canNotify()) return
        val notification = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("DiiCa 图鉴下载")
            .setContentText(summary)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(DONE_ID, notification) }
    }

    private companion object {
        const val PROGRESS_ID = 1
        const val DONE_ID = 2
    }
}
