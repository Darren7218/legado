package io.legado.app.help

import io.legado.app.data.entities.BaseSource
import io.legado.app.exception.ConcurrentException
import io.legado.app.model.analyzeRule.AnalyzeUrl.ConcurrentRecord
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap

class ConcurrentRateLimiter(source: BaseSource?) {

    companion object {
        val concurrentRecordMap = ConcurrentHashMap<String, ConcurrentRecord>()

        internal fun parseConcurrentRate(concurrentRate: String?): Pair<Int, Int>? {
            val trimmed = concurrentRate?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
                ?: return null
            val rateIndex = trimmed.indexOf('/')
            return if (rateIndex > 0) {
                val accessLimit = trimmed.take(rateIndex).trim().toIntOrNull()
                val interval = trimmed.substring(rateIndex + 1).trim().toIntOrNull()
                if (accessLimit != null && interval != null && accessLimit > 0 && interval > 0) {
                    accessLimit to interval
                } else {
                    null
                }
            } else {
                val interval = trimmed.toIntOrNull()
                if (interval != null && interval > 0) 1 to interval else null
            }
        }

        fun removeConcurrentRate(key: String) {
            concurrentRecordMap.remove(key)
        }

        internal fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

        internal fun pruneExpiredRecords(now: Long = monotonicNowMs()) {
            val iterator = concurrentRecordMap.entries.iterator()
            while (iterator.hasNext()) {
                val (entryKey, record) = iterator.next()
                val expired = synchronized(record) {
                    now >= record.time + record.interval.toLong() + 60_000L
                }
                if (expired) {
                    concurrentRecordMap.remove(entryKey, record)
                }
            }
        }

        /**
         * 更新并发率
         */
        fun updateConcurrentRate(key: String, concurrentRate: String) {
            val (accessLimit, interval) = parseConcurrentRate(concurrentRate) ?: return
            concurrentRecordMap.compute(key) { _, record ->
                if (record == null) {
                    ConcurrentRecord(
                        monotonicNowMs(),
                        accessLimit,
                        interval,
                        0,
                    )
                } else {
                    synchronized(record) {
                        record.accessLimit = accessLimit
                        record.interval = interval
                    }
                    record
                }
            }
        }
    }

    private val concurrentRate = source?.concurrentRate
    private val key = source?.getKey()
    /**
     * 开始访问,并发判断
     */
    @Throws(ConcurrentException::class)
    private fun fetchStart(): ConcurrentRecord? {
        val (accessLimit, interval) = parseConcurrentRate(concurrentRate) ?: return null
        val key = key ?: return null
        val nowMs = monotonicNowMs()
        if (concurrentRecordMap.size > 256) {
            pruneExpiredRecords(nowMs)
        }
        var isNewRecord = false
        val fetchRecord = concurrentRecordMap.computeIfAbsent(key) {
            isNewRecord = true
            ConcurrentRecord(nowMs, accessLimit, interval, 1)
        }
        if (isNewRecord) return fetchRecord
        val waitTime: Long = synchronized(fetchRecord) {
            //并发控制为 次数/毫秒 , 非并发实际为1/毫秒
            val nextTime = fetchRecord.time + fetchRecord.interval.toLong()
            val nowTime = monotonicNowMs()
            if (nowTime >= nextTime || nowTime < fetchRecord.time) {
                //已经过了限制时间,重置开始时间
                fetchRecord.time = nowTime
                fetchRecord.frequency = 1
                return@synchronized 0
            }
            if (fetchRecord.frequency < fetchRecord.accessLimit) {
                fetchRecord.frequency ++
                return@synchronized 0
            } else {
                return@synchronized (nextTime - nowTime).coerceAtMost(fetchRecord.interval.toLong())
            }
        }
        if (waitTime > 0) {
            throw ConcurrentException(
                "根据并发率还需等待${waitTime}毫秒才可以访问",
                waitTime = waitTime
            )
        }
        return fetchRecord
    }

    /**
     * 获取并发记录，若处于并发限制状态下则会等待
     */
    suspend fun getConcurrentRecord(): ConcurrentRecord? {
        while (true) {
            try {
                return fetchStart()
            } catch (e: ConcurrentException) {
                delay(e.waitTime)
            }
        }
    }

    fun getConcurrentRecordBlocking(): ConcurrentRecord? {
        while (true) {
            try {
                return fetchStart()
            } catch (e: ConcurrentException) {
                Thread.sleep(e.waitTime)
            }
        }
    }

    suspend inline fun <T> withLimit(block: () -> T): T {
        getConcurrentRecord()
        return block()
    }

    inline fun <T> withLimitBlocking(block: () -> T): T {
        getConcurrentRecordBlocking()
        return block()
    }

}
