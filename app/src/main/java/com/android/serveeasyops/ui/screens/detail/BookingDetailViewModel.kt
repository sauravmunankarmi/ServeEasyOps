package com.android.serveeasyops.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.R
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.Response

internal data class DetailRequest(
    val id: String = "", val busy: Boolean = true, val missing: Boolean = false,
    val error: Int? = null, val revision: Long? = null, val status: BookingStatus? = null,
)

@HiltViewModel
class BookingDetailViewModel @Inject constructor(private val repository: BookingRepository) : ViewModel() {
    private val requests = MutableStateFlow(DetailRequest())
    internal val request = requests.asStateFlow()
    private var read: Job? = null
    private var generation = 0L

    internal fun observe(id: String) = repository.observeBooking(id)

    internal fun load(id: String) {
        read?.cancel()
        val token = ++generation
        requests.value = DetailRequest(id)
        read = viewModelScope.launch {
            fetch(token, id)
        }
    }

    private suspend fun fetch(token: Long, id: String, message: Int? = null) {
        try {
            publish(token, result(id, repository.getBooking(id), R.string.detail_load_error, message))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            publish(token, DetailRequest(id, busy = false, error = R.string.detail_load_error))
        }
    }

    internal fun change(id: String, target: BookingStatus) {
        val previous = requests.value
        val revision = previous.revision ?: return
        if (id != previous.id || previous.busy || previous.status?.canTransitionTo(target) != true) return
        val token = generation
        requests.value = previous.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val response = repository.changeStatus(id, target, revision)
                if (response.code() == 409) {
                    response.errorBody()?.close()
                    fetch(token, id, R.string.stale_booking)
                } else if (response.isSuccessful || response.code() == 404) {
                    publish(token, result(id, response, R.string.update_error))
                } else {
                    response.errorBody()?.close()
                    publish(token, previous.copy(error = R.string.update_error))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                publish(token, previous.copy(error = R.string.update_error))
            }
        }
    }

    private fun result(id: String, response: Response<BookingResponse>, failure: Int, message: Int? = null): DetailRequest {
        val body = response.body()
        response.errorBody()?.close()
        return when {
            response.code() == 404 -> DetailRequest(id, busy = false, missing = true)
            !response.isSuccessful || body?.revision == null -> DetailRequest(id, busy = false, error = failure)
            else -> DetailRequest(id, busy = false, revision = body.revision, status = body.status?.let(BookingStatus::fromWireValue), error = message)
        }
    }

    private fun publish(token: Long, state: DetailRequest) {
        if (token == generation) requests.value = state
    }
}
