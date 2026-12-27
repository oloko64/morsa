package io.github.oloko64.morsa.job

import kotlinx.coroutines.flow.Flow

/** Long work that [JobService] keeps alive and shows in a notification. */
internal interface Job {
    val status: Flow<JobStatus>
    val isBusy: Boolean

    fun cancel()
}

internal sealed interface JobStatus {
    data class Running(val title: String, val fraction: Float?) : JobStatus

    /** [title] is null when there is nothing to announce. */
    data class Stopped(val title: String?, val text: String?) : JobStatus
}
