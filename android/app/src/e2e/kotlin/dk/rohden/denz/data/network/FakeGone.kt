package dk.rohden.denz.data.network

import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

private const val GONE = 410

/** The answer of the backend for a deleted account, for the fake Denz APIs. */
internal fun accountGone() = HttpException(Response.error<Unit>(GONE, "".toResponseBody()))
