package com.android.serveeasyops.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.R
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class DetailRequest(
    val id: String = "", val busy: Boolean = true, val missing: Boolean = false,
    val error: Int? = null,
)

@HiltViewModel
class BookingDetailViewModel @Inject constructor(private val repository: BookingRepository) : ViewModel() {
    private val requests = MutableStateFlow(DetailRequest())
    internal val request = requests.asStateFlow()
    private var read: Job? = null
    private var generation = 0L

    internal fun observe(id: String) = repository.observeDetail(id)

    internal fun load(id: String) {
        read?.cancel()
        val token = ++generation
        requests.value = DetailRequest(id)
        read = viewModelScope.launch {
            try {
                val response = repository.getBooking(id)
                response.errorBody()?.close()
                val result = when {
                    response.code() == 404 -> DetailRequest(id, busy = false, missing = true)
                    !response.isSuccessful -> DetailRequest(id, busy = false, error = R.string.detail_load_error)
                    else -> DetailRequest(id, busy = false)
                }
                publish(token, result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                publish(token, DetailRequest(id, busy = false, error = R.string.detail_load_error))
            }
        }
    }

    internal fun change(id: String, target: BookingStatus) {
        val previous = requests.value
        if (id != previous.id || previous.busy || previous.missing) return
        val token = generation
        requests.value = previous.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                repository.queueStatusChange(id, target)
                publish(token, previous)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                publish(token, previous.copy(error = R.string.update_error))
            }
        }
    }

    private fun publish(token: Long, state: DetailRequest) {
        if (token == generation) requests.value = state
    }
}
