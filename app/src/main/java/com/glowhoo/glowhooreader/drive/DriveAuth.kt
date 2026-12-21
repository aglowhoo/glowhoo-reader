package com.glowhoo.glowhooreader.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** ドライブへの許可をもらい直す必要がある（ログインの画面を出す必要がある） */
class NeedsSignInException : Exception("Google ドライブにもう一度ログインしてください")

/**
 * Google ドライブの許可（Authorization API）。
 * - drive.appdata：ドライブの中のアプリ専用の隠しフォルダだけを使う。本の EPUB とフォルダ、読書位置などの同期ファイルを置く
 *   （3.0 からは、マイドライブのほかのファイルは見ない。drive.readonly は 2026-12-15 に外した）
 * Android クライアントにはシークレットがなく、パッケージ名と署名鍵の SHA-1 で Google Cloud の設定と紐づく
 */
object DriveAuth {
    private val scopes = listOf(
        Scope("https://www.googleapis.com/auth/drive.appdata"),
    )

    sealed interface Result {
        data class Granted(val token: String, val email: String?) : Result
        /** 利用者に許可の画面を出す必要がある。pendingIntent を開く */
        data class NeedsUser(val pendingIntent: PendingIntent) : Result
    }

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(scopes).build()

    /** 許可をもらう。すでに許可されていれば、画面を出さずに鍵（アクセストークン）が返る */
    suspend fun authorize(context: Context): Result = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context)
            .authorize(request())
            .addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) cont.resume(Result.NeedsUser(pi))
                else cont.resume(granted(r))
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** 許可の画面から戻ってきたときの結果 */
    fun fromIntent(context: Context, data: Intent?): Result.Granted =
        granted(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))

    private fun granted(r: AuthorizationResult): Result.Granted {
        val token = r.accessToken ?: throw IllegalStateException("Google から鍵を受け取れませんでした")
        cached = token
        cachedAt = System.currentTimeMillis()
        val email = runCatching { r.toGoogleSignInAccount()?.email }.getOrNull()
        return Result.Granted(token, email)
    }

    // 鍵は 1 時間ほどで切れるので、45 分たったら取り直す
    @Volatile private var cached: String? = null
    @Volatile private var cachedAt = 0L
    private const val TOKEN_LIFE = 45 * 60 * 1000L

    /** 裏で使う鍵。画面を出さないともらえないときは NeedsSignInException */
    suspend fun token(context: Context): String {
        cached?.let { if (System.currentTimeMillis() - cachedAt < TOKEN_LIFE) return it }
        return when (val r = authorize(context)) {
            is Result.Granted -> r.token
            is Result.NeedsUser -> throw NeedsSignInException()
        }
    }

    /** 鍵が使えなかったとき（401）に呼ぶ。次は取り直す */
    fun invalidate() {
        cached = null
    }
}
