package io.github.deskezz_exe.reanyphone.system

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Something long the app does for the user, such as a download; [fraction] is null while unknown. */
data class JobInfo(val title: String, val fraction: Float?)

/**
 * Long work that must go on when the user leaves the app: model downloads, agent updates. While any runs,
 * [JobsService] keeps the app alive and shows it in a notification.
 */
class BackgroundJobs(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<String, Job>()
    private val _jobs = MutableStateFlow<Map<String, JobInfo>>(emptyMap())
    val jobs: StateFlow<Map<String, JobInfo>> = _jobs.asStateFlow()

    fun isRunning(id: String) = id in running

    /**
     * Runs [block] unless a job with [id] runs already. [block] reports its progress through the function it
     * gets. Call from the visible app: Android lets only a visible app start the service.
     */
    fun launch(id: String, title: String, block: suspend (progress: (Float?) -> Unit) -> Unit) {
        if (id in running) return
        _jobs.update { it + (id to JobInfo(title, null)) }
        JobsService.start(context)
        running[id] = scope.launch {
            try {
                block { fraction ->
                    _jobs.update { jobs -> jobs[id]?.let { jobs + (id to it.copy(fraction = fraction)) } ?: jobs }
                }
            } finally {
                running.remove(id)
                _jobs.update { it - id }
            }
        }
    }

    fun cancel(id: String) {
        running[id]?.cancel()
    }
}
