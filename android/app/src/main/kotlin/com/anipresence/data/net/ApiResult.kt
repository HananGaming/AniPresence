package com.anipresence.data.net

/** Typed result of a provider API call, without leaking exceptions to the UI. */
sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    /** Token missing, expired or rejected (HTTP 401/403). Re-authentication needed. */
    data object Unauthorized : ApiResult<Nothing>

    /** Provider asked us to slow down (HTTP 429). Retry later. */
    data object RateLimited : ApiResult<Nothing>

    /** No connectivity, DNS failure or timeout. Retryable. */
    data object NetworkError : ApiResult<Nothing>

    /** Any other provider or parsing error. [message] never contains tokens. */
    data class Failure(val message: String? = null) : ApiResult<Nothing>
}

inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(value))
    ApiResult.Unauthorized -> ApiResult.Unauthorized
    ApiResult.RateLimited -> ApiResult.RateLimited
    ApiResult.NetworkError -> ApiResult.NetworkError
    is ApiResult.Failure -> this
}

fun <T> ApiResult<T>.getOrNull(): T? = (this as? ApiResult.Success)?.value
