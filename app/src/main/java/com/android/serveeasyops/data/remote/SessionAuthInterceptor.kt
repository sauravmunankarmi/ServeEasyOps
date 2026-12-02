package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import java.io.IOException
import javax.inject.Inject
import okhttp3.Interceptor
import okhttp3.Response

object RequiresSession
internal class SessionChangedException : IOException("The booking sync session ended")

class SessionAuthInterceptor @Inject constructor(
    private val sessions: SessionManager,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.tag(RequiresSession::class.java) == null) return chain.proceed(request)
        val session = sessions.currentSession()
        val expected = request.tag(StoredSession::class.java)
        if (expected != null && expected !== session) throw SessionChangedException()
        if (session == null) return chain.proceed(request)
        val authorization = "Bearer ${session.token}"
        val response = chain.proceed(request.newBuilder().header("Authorization", authorization).build())
        if (response.code == 401 && response.request.header("Authorization") == authorization) {
            sessions.expire(session)
        }
        return response
    }
}
