package app.scanova.feature.documents.sharing

import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult

/** Something a screen gets from the server before it can show it. */
internal sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>

    data class Failed(val error: AppError) : Loaded<Nothing>

    data class Ready<T>(val value: T) : Loaded<T>
}

internal val <T> Loaded<T>.valueOrNull: T? get() = (this as? Loaded.Ready<T>)?.value

internal fun <T> AppResult<T>.toLoaded(): Loaded<T> = when (this) {
    is AppResult.Success -> Loaded.Ready(value)
    is AppResult.Failure -> Loaded.Failed(error)
}

/** The server's one answer for "never existed", "ended" and "not for you". */
internal val AppError.isNotFound: Boolean get() = this is AppError.Api && code == ApiErrorCode.NOT_FOUND
