package com.android.serveeasyops.data.remote

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.Invocation

internal class ApiFailureInterceptor(
    private val variant: String,
    private val report: (operation: String, statusClass: String, variant: String) -> Unit,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val method = request.tag(Invocation::class.java)?.method() ?: return chain.proceed(request)
        if (method.declaringClass != ApiService::class.java) return chain.proceed(request)

        val response = try {
            chain.proceed(request)
        } catch (failure: IOException) {
            if (!chain.call().isCanceled()) report(method.name, "transport", variant)
            throw failure
        }
        if (!response.isSuccessful) report(method.name, "${response.code / 100}xx", variant)
        return response
    }
}
