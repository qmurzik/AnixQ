package ru.qmods.anixq.mobile

import ru.qmods.anixq.tv.data.sources.AnimeSources
import ru.qmods.anixq.tv.data.sources.qualityHeight
import ru.qmods.anixq.tv.data.Profiles
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.qmods.anixq.mobile.data.PlaybackHistory
import ru.qmods.anixq.tv.data.Api
import ru.qmods.anixq.tv.data.Bookmark
import ru.qmods.anixq.tv.data.Store
import ru.qmods.anixq.tv.data.Title
import java.util.concurrent.TimeUnit

/**
 * "Вышла новая серия": every few hours, in the background, the titles you're watching are checked;
 * a new episode gives a notification that opens the title. Also refreshes the "Продолжить" widget.
 */
class NewEpisodesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        Store.devicePrefix = "and"; Store.deviceName = "Android"
        Store.init(ctx)
        PlaybackHistory.init(ctx)
        ru.qmods.anixq.mobile.data.Downloads.init(ctx)
        ContinueWidget.refresh(ctx)
        NewEpisodes.check(ctx)
        return Result.success()
    }
}

object NewEpisodes {
    private const val CHANNEL = "new-episodes"

    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<NewEpisodesWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("new-episodes", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Titles worth checking: "Смотрю" plus anything watched in the last month. */
    private fun candidates(): List<Title> {
        val now = System.currentTimeMillis() / 1000.0
        val recent = PlaybackHistory.entries().filter { now - it.at < 30 * 86_400 }.map { it.title }
        return (Store.titles(Bookmark.WATCHING) + recent).distinctBy { it.id }.take(40)
    }

    suspend fun check(context: Context) {
        val prefs = context.getSharedPreferences("episodes-known", Context.MODE_PRIVATE)
        val profile = Profiles.current.value?.id
        var checks = 6
        val candidates = candidates()
        val media=ru.qmods.anixq.mobile.ui.mediaPrefs(context)
        val now=java.util.Calendar.getInstance()
        val hour=now.get(java.util.Calendar.HOUR_OF_DAY)
        val evening=media.getBoolean("evening",false) && hour in 12..21 &&
            media.getLong("eveningAt",0)<System.currentTimeMillis()-18*3600_000L &&
            context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered==false &&
            ru.qmods.anixq.mobile.data.Downloads.smart
        val usual = if(evening) PlaybackHistory.continueEntries().filter { entry ->
            val time=java.util.Calendar.getInstance().apply { timeInMillis=(entry.at*1000).toLong() }
            time.get(java.util.Calendar.HOUR_OF_DAY)>=17 && entry.at*1000>System.currentTimeMillis()-7*86400_000L
        }.firstOrNull() else null
        val cursor = prefs.getInt("cursor:$profile",0).coerceIn(0,candidates.size)
        prefs.edit().putInt("cursor:$profile",(cursor+6) % maxOf(candidates.size,1)).apply()
        for (t in candidates.drop(cursor) + candidates.take(cursor)) {
            if (Profiles.current.value?.id != profile) return
            val eps = try { AnimeSources.episodes(t) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { continue }
            if (eps.isEmpty() || profile != Profiles.current.value?.id) continue
            val key = "${ru.qmods.anixq.tv.data.Profiles.current.value?.id}:t${t.id}"
            if(usual!=null && usual.title.slug==t.slug) {
                val next=ru.qmods.anixq.mobile.data.HomeDownloads.nextEpisodes(usual,eps) {
                    Store.isWatched(t,it.number) || ru.qmods.anixq.mobile.data.Downloads.item(it.id)!=null
                }
                if(next.isNotEmpty()) {
                    ru.qmods.anixq.mobile.data.Downloads.enqueue(t,eps,next,usual.teamId,true) {}
                    media.edit().putLong("eveningAt",System.currentTimeMillis()).apply()
                }
            }
            val known = prefs.getInt(key, -1)
            if (known < 0) { prefs.edit().putInt(key, eps.size).apply(); continue }
            if (eps.size <= known) continue
            val last = eps.last()
            val dub = Store.waitDub && Store.hasPlaybackChoice(t)
            if (dub || Store.waitHD) {
                if (checks-- <= 0) continue
                val ready = try {
                    kotlinx.coroutines.withTimeoutOrNull(12000) {
                        val players = AnimeSources.players(t, last).filter(AnimeSources::supported)
                        val selected = if (dub) listOfNotNull(Store.playbackChoice(t, players)) else players
                        selected.any { player ->
                            !Store.waitHD || player.hrefs.keys.any { qualityHeight(it) in 1080..8640 }
                        }
                    } == true
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { false }
                if (profile != Profiles.current.value?.id) return
                if (!ready) {
                    prefs.edit().putString("waiting:$key",last.number).apply()
                    continue
                }
            }
            prefs.edit().remove("waiting:$key").putInt(key, eps.size).apply()
            notify(context, t, if (eps.size - known == 1) "Вышла серия ${last.number}" else "Вышли серии ${eps[known].number}–${last.number}")
        }
    }

    private fun notify(context: Context, t: Title, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Новые серии", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Когда выходит серия того, что вы смотрите"
            })
        }
        val open = PendingIntent.getActivity(context, t.id,
            Intent(Intent.ACTION_VIEW, Uri.parse("anixq://title/${t.slug}"), context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(t.title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(t.id, n) }
    }
}
