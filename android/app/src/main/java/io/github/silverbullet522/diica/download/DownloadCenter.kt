package io.github.silverbullet522.diica.download

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.DownloadStats
import io.github.silverbullet522.diica.data.Item
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface DownloadJob {
    val label: String

    data class Packs(val packs: List<Collection>) : DownloadJob {
        override val label get() = "下载 ${packs.size} 个卡包"
    }

    /** context: the pack's loaded cards in order, for consistent names of repeated titles. */
    data class Cards(val pack: Collection, val items: List<Item>, val context: List<Item>) : DownloadJob {
        override val label get() = "下载 ${items.size} 张卡片"
    }
}

data class DownloadStatus(
    val running: Boolean = false,
    val message: String = "",
    val done: Int = 0,
    val total: Int = 0,
    /** Shown after a run finishes, until dismissed. */
    val summary: String? = null,
    val failures: List<String> = emptyList(),
    val showFailures: Boolean = false,
)

/** One download at a time, run by [DownloadWorker]; screens observe [status]. */
object DownloadCenter {
    private const val WORK_NAME = "download"
    private val jobs = ConcurrentHashMap<UUID, DownloadJob>()
    private val failures = mutableListOf<String>()
    private val mutableStatus = MutableStateFlow(DownloadStatus())
    val status: StateFlow<DownloadStatus> = mutableStatus.asStateFlow()
    private var workId: UUID? = null

    fun start(context: Context, job: DownloadJob) {
        if (mutableStatus.value.running) return
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        jobs[request.id] = job
        workId = request.id
        synchronized(failures) { failures.clear() }
        mutableStatus.value = DownloadStatus(running = true, message = job.label + "…")
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        val id = workId ?: return
        mutableStatus.update { it.copy(message = "正在取消下载…") }
        WorkManager.getInstance(context).cancelWorkById(id)
        // Not started yet: the worker will never report back.
        if (jobs.remove(id) != null) cancelled()
    }

    fun dismiss() {
        mutableStatus.update { if (it.running) it else DownloadStatus() }
    }

    fun hideFailures() {
        mutableStatus.update { it.copy(showFailures = false) }
    }

    internal fun take(id: UUID): DownloadJob? = jobs.remove(id)

    internal fun progress(message: String, done: Int, total: Int) {
        if (message.startsWith("失败：") || message.startsWith("缺少图片链接：")) {
            synchronized(failures) { failures += message }
        }
        mutableStatus.update { it.copy(message = message, done = done, total = total) }
    }

    internal fun finished(stats: DownloadStats): String {
        val summary = "下载完成：新保存 ${stats.saved}，跳过 ${stats.skipped}，失败 ${stats.failed}。"
        val failed = synchronized(failures) { failures.take(8) }
        mutableStatus.update {
            DownloadStatus(message = summary, done = it.total, total = it.total, summary = summary,
                failures = failed, showFailures = stats.failed > 0)
        }
        return summary
    }

    internal fun cancelled() {
        mutableStatus.update { DownloadStatus(summary = "已取消。再次下载会跳过已完成的文件。") }
    }

    internal fun failed(message: String) {
        mutableStatus.update { DownloadStatus(summary = "下载失败：$message") }
    }
}
