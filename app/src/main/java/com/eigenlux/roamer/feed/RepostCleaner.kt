package com.eigenlux.roamer.feed

import android.content.Context
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.chat.StreakApi
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer

/** Takes back every repost of the signed-in account with TikTok's own two calls. */
object RepostCleaner {
    private const val USER_SERVICE = "com.ss.android.ugc.aweme.framework.services.IUserService"
    private const val UPVOTE_SERVICE = "com.ss.android.ugc.aweme.upvote.service.UpvoteServiceImpl"
    private const val UPVOTE_API = "com.ss.android.ugc.aweme.upvote.api.UpvoteApi"
    private const val CARRIER = "com.ss.android.ugc.aweme.feed.model.upvote.CarrierType"
    private const val PAGE = 20
    private const val MAX_PAGES = 500
    private const val BARREN_PAGES = 3
    private const val PAGE_PAUSE_MS = 400L
    private const val PAUSE_MS = 1_500L
    private const val ANSWER_MS = 30_000L
    private const val MAX_FAILURES = 3

    interface Progress {
        fun wanted(): Boolean
        fun removed(done: Int)
    }

    class Repost(
        @JvmField val item: String,
        @JvmField val carrier: Int,
    )

    fun interface PageSource {
        @Throws(Exception::class)
        fun load(offset: Long): Any?
    }

    fun interface Account {
        @Throws(Exception::class)
        fun current(): String?
    }

    class AccountChanged : IOException("account changed")

    class Batch internal constructor(
        private val owner: String,
        items: List<Repost>,
    ) {
        @JvmField
        val items: List<Repost> = Collections.unmodifiableList(items)

        @Throws(Exception::class)
        fun checkOwner(account: Account) {
            requireOwner(owner, account)
        }
    }

    @Throws(Exception::class)
    private fun owner(loader: ClassLoader): String? =
        Reflect.call(StreakApi.service(loader, USER_SERVICE), "getCurrentUserID") as? String

    @Throws(Exception::class)
    private fun requireOwner(expected: String?, account: Account) {
        if (expected.isNullOrBlank() || expected == "0" || expected != account.current()) {
            throw AccountChanged()
        }
    }

    @JvmStatic
    @Throws(Exception::class)
    fun list(context: Context, wanted: BooleanSupplier, progress: IntConsumer): Batch {
        val loader = context.classLoader
        val id = owner(loader)
        val service = Class.forName(UPVOTE_SERVICE, true, loader).getConstructor().newInstance()
        val page = pageMethod(service.javaClass)
        return collect(
            id,
            Account { owner(loader) },
            itemCarrier(loader),
            PageSource { offset -> await(page.invoke(service, id, offset, PAGE, null)) },
            wanted,
            progress,
            PAGE_PAUSE_MS,
        )
    }

    @JvmStatic
    @Throws(Exception::class)
    fun collect(
        owner: String?,
        account: Account,
        carrier: Int,
        source: PageSource,
        wanted: BooleanSupplier,
        progress: IntConsumer,
        pause: Long,
    ): Batch {
        val found = LinkedHashMap<String, Repost>()
        var barren = 0
        for (number in 0 until MAX_PAGES) {
            if (!wanted.asBoolean || Thread.currentThread().isInterrupted) throw InterruptedException()
            requireOwner(owner, account)
            val answer = source.load(number.toLong() * PAGE)
            if (!wanted.asBoolean || Thread.currentThread().isInterrupted) throw InterruptedException()
            requireOwner(owner, account)
            check(answer)
            val posts = Reflect.get(answer, "repostList") as? List<*>
            val more = Reflect.get(answer, "hasMore") as? Boolean
            if (posts == null || more == null) throw IOException("incomplete page")
            val before = found.size
            for (post in posts) {
                val repost = repost(post, carrier) ?: throw IOException("invalid item")
                found[repost.item] = repost
            }
            if (found.size != before) progress.accept(found.size)
            if (!more) return Batch(owner!!, ArrayList(found.values))
            barren = if (found.size == before) barren + 1 else 0
            if (barren >= BARREN_PAGES || number + 1 == MAX_PAGES) break
            if (!wanted.asBoolean) throw InterruptedException()
            if (pause > 0) Thread.sleep(pause)
        }
        throw IOException("incomplete list")
    }

    @JvmStatic
    @Throws(Exception::class)
    fun remove(context: Context, batch: Batch, progress: Progress): Int {
        val account = Account { owner(context.classLoader) }
        batch.checkOwner(account)
        val type = Class.forName(UPVOTE_API, true, context.classLoader)
        val api = single(type)
        val delete = Reflect.publicMethods(type).lastOrNull { it.name == "deleteUpvote" && it.parameterCount == 4 }
        if (api == null || delete == null) throw IOException("delete call not found")
        var done = 0
        var failures = 0
        for (repost in batch.items) {
            if (!progress.wanted() || Thread.currentThread().isInterrupted) break
            batch.checkOwner(account)
            if (!progress.wanted() || Thread.currentThread().isInterrupted) break
            try {
                check(await(delete.invoke(api, repost.item, repost.carrier, null, null)))
                failures = 0
                progress.removed(++done)
            } catch (_: IOException) {
                RuntimeLog.log("repost cleaner: request refused")
                if (++failures >= MAX_FAILURES) break
            } catch (_: InvocationTargetException) {
                RuntimeLog.log("repost cleaner: request refused")
                if (++failures >= MAX_FAILURES) break
            }
            if (progress.wanted() && repost !== batch.items.last()) Thread.sleep(PAUSE_MS)
        }
        RuntimeLog.log("repost cleaner: removed $done of ${batch.items.size}")
        return done
    }

    @Throws(IOException::class)
    private fun pageMethod(service: Class<*>): Method {
        var found: Method? = null
        for (method in Reflect.publicMethods(service)) {
            val p = method.parameterTypes
            if (p.size != 4 || p[0] != String::class.java || p[1] != Long::class.javaPrimitiveType ||
                p[2] != Int::class.javaPrimitiveType || p[3] != Integer::class.java
            ) {
                continue
            }
            if (found != null) throw IOException("repost list call is not unique")
            found = method
        }
        return found ?: throw IOException("repost list call not found")
    }

    @Throws(IllegalAccessException::class)
    private fun single(type: Class<*>): Any? {
        for (field in Reflect.fields(type)) {
            if (!Modifier.isStatic(field.modifiers) || field.type != type) continue
            field.isAccessible = true
            return field.get(null)
        }
        return null
    }

    private fun repost(post: Any?, carrier: Int): Repost? {
        val id = Reflect.call(post, "getAid") as? String ?: return null
        if (id.isEmpty() || id.length > 20 || id[0] == '0') return null
        if (id.any { it < '0' || it > '9' }) return null
        return Repost(id, carrier)
    }

    @Throws(Exception::class)
    private fun itemCarrier(loader: ClassLoader): Int {
        val constants = Class.forName(CARRIER, true, loader).enumConstants ?: throw IOException("carrier type not found")
        for (constant in constants) {
            if ((constant as Enum<*>).name != "ITEM") continue
            val value = Reflect.call(constant, "getValue")
            if (value is Number) return value.toInt()
        }
        throw IOException("carrier type not found")
    }

    @Throws(IOException::class)
    private fun check(answer: Any?) {
        if (answer == null) throw IOException("missing response")
        val code = Reflect.get(answer, "status_code") ?: Reflect.get(answer, "statusCode")
        if (code != null && (code !is Number || code.toLong() != 0L)) {
            throw IOException("request refused")
        }
    }

    @Throws(Exception::class)
    private fun await(source: Any?): Any? {
        if (source == null) throw IOException("no answer")
        val subscribe = subscribe(source.javaClass)
        val listener = subscribe.parameterTypes[0]
        val value = arrayOfNulls<Any>(1)
        val failure = arrayOfNulls<Throwable>(1)
        val answered = CountDownLatch(1)
        var subscribed = false
        val proxy = Proxy.newProxyInstance(listener.classLoader, arrayOf(listener)) { p, method, args ->
            if (method.declaringClass == Any::class.java) {
                return@newProxyInstance when (method.name) {
                    "equals" -> args != null && p === args[0]
                    "hashCode" -> System.identityHashCode(p)
                    else -> "repost cleaner listener"
                }
            }
            if (args == null || args.isEmpty()) {
                answered.countDown()
            } else if (args[0] is Throwable) {
                failure[0] = args[0] as Throwable
                answered.countDown()
            } else if (!subscribed) {
                subscribed = true
            } else {
                if (value[0] == null) value[0] = args[0]
                answered.countDown()
            }
            null
        }
        subscribe.isAccessible = true
        subscribe.invoke(source, proxy)
        if (!answered.await(ANSWER_MS, TimeUnit.MILLISECONDS)) throw IOException("no answer in time")
        failure[0]?.let { throw IOException("request failed", it) }
        return value[0]
    }

    @Throws(IOException::class)
    private fun subscribe(type: Class<*>): Method {
        var current: Class<*>? = type
        while (current != null) {
            for (source in current.interfaces) {
                val methods = source.methods
                if (methods.size == 1 && methods[0].parameterCount == 1 && methods[0].parameterTypes[0].isInterface) {
                    return methods[0]
                }
            }
            current = current.superclass
        }
        throw IOException("not a stream: ${type.name}")
    }
}
