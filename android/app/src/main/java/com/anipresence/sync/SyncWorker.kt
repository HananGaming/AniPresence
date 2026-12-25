package com.anipresence.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.anipresence.BuildConfig
import com.anipresence.data.SettingsStore
import java.util.concurrent.TimeUnit

/**
 * Drains the coalesced sync queue. Plain blocking [Worker] (all network
 * calls are synchronous OkHttp). Transient failures retry with backoff;
 * 401s are surfaced as "reconnect needed" instead of looping.
 */
class SyncWorker(appContext: Context, params: WorkerParameters) :
    Worker(appContext, params) {

    override fun doWork(): ListenableWorker.Result {
        val ctx = applicationContext
        val db = MediaDbHelper(ctx)
        val vault = TokenVault(ctx)
        val settings = SettingsStore(ctx)
        val jobs = db.pendingJobs()
        if (jobs.isEmpty()) return Result.success()

        var retry = false
        for (job in jobs) {
            try {
                when (job.provider) {
                    "anilist" -> {
                        val token = vault.get(TokenVault.ANILIST_TOKEN)
                        if (token.isNullOrBlank()) {
                            // Not connected: drop silently (rebuilt when re-linked).
                            db.deleteJob(job.id)
                            continue
                        }
                        AniListClient().saveProgress(token, job.mediaId, job.progress)
                    }
                    "mal" -> {
                        val client = MalClient(BuildConfig.MAL_CLIENT_ID)
                        val access = ensureMalAccessToken(vault, client)
                        if (access.isNullOrBlank()) {
                            db.deleteJob(job.id)
                            continue
                        }
                        client.patchProgress(access, job.mediaId, job.progress)
                    }
                    else -> db.deleteJob(job.id)
                }
                db.updateProgressById(job.provider, job.mediaId, job.progress)
                db.deleteJob(job.id)
            } catch (e: ProviderException) {
                when {
                    e.code == 401 || e.code == 403 -> {
                        settings.setNeedsReauth(job.provider, true)
                        db.deleteJob(job.id)
                    }
                    e.retryable -> {
                        db.bumpAttempts(job.id)
                        retry = true
                    }
                    else -> db.deleteJob(job.id)
                }
            } catch (t: Throwable) {
                db.bumpAttempts(job.id)
                retry = true
            }
        }
        return if (retry) Result.retry() else Result.success()
    }

    private fun ensureMalAccessToken(vault: TokenVault, client: MalClient): String? {
        val access = vault.get(TokenVault.MAL_ACCESS_TOKEN) ?: return null
        val expirySec = vault.get(TokenVault.MAL_EXPIRY_EPOCH_SEC)?.toLongOrNull() ?: 0L
        val nowSec = System.currentTimeMillis() / 1000
        if (expirySec > nowSec + 60) return access
        val refresh = vault.get(TokenVault.MAL_REFRESH_TOKEN) ?: return access
        return try {
            val tokens = client.refresh(refresh)
            vault.put(TokenVault.MAL_ACCESS_TOKEN, tokens.accessToken)
            // MAL rotates refresh tokens: always store the newest one.
            vault.put(TokenVault.MAL_REFRESH_TOKEN, tokens.refreshToken)
            vault.put(
                TokenVault.MAL_EXPIRY_EPOCH_SEC,
                (nowSec + tokens.expiresInSeconds).toString()
            )
            tokens.accessToken
        } catch (t: Throwable) {
            access // fall through; a 401 from the real call will flag re-auth
        }
    }
}

object SyncScheduler {
    fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("anipresence-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}
