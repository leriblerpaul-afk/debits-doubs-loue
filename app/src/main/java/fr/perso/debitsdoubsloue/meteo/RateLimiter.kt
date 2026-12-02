package fr.perso.debitsdoubsloue.meteo

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Limiteur global des appels Météo-France : au plus [maxPerMinute] requêtes sur 60 s glissantes,
 * au moins [minSpacingMs] entre deux requêtes, et pause imposée après un 429 / 5xx.
 */
class RateLimiter(
    private val maxPerMinute: Int = 40,
    private val minSpacingMs: Long = 250,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    private val stamps = ArrayDeque<Long>()
    private var blockedUntil = 0L

    /** Délai d'attente nécessaire avant la prochaine requête (0 si immédiat). */
    fun waitNeeded(now: Long): Long {
        while (stamps.isNotEmpty() && now - stamps.first() >= 60_000) stamps.removeFirst()
        var wait = maxOf(0L, blockedUntil - now)
        stamps.lastOrNull()?.let { wait = maxOf(wait, it + minSpacingMs - now) }
        if (stamps.size >= maxPerMinute) wait = maxOf(wait, stamps.first() + 60_000 - now)
        return wait
    }

    suspend fun acquire() = mutex.withLock {
        while (true) {
            val w = waitNeeded(clock())
            if (w <= 0) break
            sleeper(w)
        }
        stamps.addLast(clock())
    }

    /** À appeler après un 429 ou un 5xx : pause de [ms] (Retry-After ou backoff exponentiel). */
    fun penalize(ms: Long) { blockedUntil = maxOf(blockedUntil, clock() + ms) }

    val recentCount: Int get() { waitNeeded(clock()); return stamps.size }
}
