package com.eigenlux.roamer.chat

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import org.json.JSONException
import org.json.JSONObject
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BooleanSupplier

class StreakSender @Throws(ReflectiveOperationException::class) constructor(
    private val context: Context,
    private val loader: ClassLoader?
) {
    private val service: Any
    private val sendMethod: Method
    private val callbackType: Class<*>
    private val messageType: Class<*>
    private val ledger: DeliveryLedger
    private val legacy: SharedPreferences
    private val friendLedger: SharedPreferences

    init {
        var resolved: Any?
        try {
            resolved = StreakApi.service(
                loader,
                "com.ss.android.ugc.aweme.im.lightinteract.api.platform.service.ILightInteractionPlatformService"
            )
        } catch (_: ReflectiveOperationException) {
            resolved = fallbackManager(loader)
        } catch (_: RuntimeException) {
            resolved = fallbackManager(loader)
        }
        service = resolved ?: throw IllegalStateException("Light interaction service unavailable")
        sendMethod = StreakSendProtocol.sendMethod(service.javaClass)
        callbackType = sendMethod.parameterTypes[9]
        messageType = StreakSendProtocol.callbackMessageType(callbackType)
        val preferences = context.getSharedPreferences("streak_delivery_v315", Context.MODE_PRIVATE)
        ledger = DeliveryLedger(PreferenceStore(preferences))
        legacy = context.getSharedPreferences("ttmod_settings", Context.MODE_PRIVATE)
        friendLedger = context.getSharedPreferences("ttmod_streak_delivery_v314", Context.MODE_PRIVATE)
    }

    private fun fallbackManager(loader: ClassLoader?): Any? {
        val manager = Class.forName(
            "com.ss.android.ugc.aweme.im.lightinteract.impl.serviceimpl.LightInteractionManager",
            false,
            loader
        )
        for (field in Reflect.fields(manager)) {
            if (Modifier.isStatic(field.modifiers) && manager.isAssignableFrom(field.type)) {
                field.isAccessible = true
                val value = field.get(null)
                if (value != null) return value
            }
        }
        return null
    }

    fun send(account: String, candidate: StreakApi.Candidate, day: String, allowed: BooleanSupplier): String {
        if (Looper.myLooper() == Looper.getMainLooper()) throw IllegalStateException("Worker required")
        if (!allowed.asBoolean) return "CANCELLED"
        val window = candidate.window() ?: return "INELIGIBLE"
        if (day == legacy.getString("auto_streak_nudge_sent_date", "") &&
            legacy.getStringSet("auto_streak_nudge_sent_conversations", emptySet())?.contains(candidate.conversation) == true
        ) return "PREVIOUS_ATTEMPT"
        val oldKey = StreakKeys.hash("window_v1_", account, candidate.conversation, window)
        if (friendLedger.contains(oldKey)) return "PREVIOUS_ATTEMPT"
        val key = StreakKeys.hash("conversation_v2_", account, candidate.conversation)
        val reservation = ledger.reserve(key, day, window, System.currentTimeMillis()) ?: return "PREVIOUS_ATTEMPT"
        ReadReceipts.automatic(candidate.conversation)

        val sticker = StreakSticker.chosen()
        if (sticker != null && allowed.asBoolean) {
            val sent = StreakSticker.send(context, loader, candidate.conversation, sticker)
            if (sent != null) {
                val state = if (sent) DeliveryLedger.State.CONFIRMED else DeliveryLedger.State.RETRY
                ledger.finish(key, reservation, state, System.currentTimeMillis())
                return state.name
            }
        }
        val callback = Receipt(key, reservation, account, candidate.conversation)
        val args = arrayOfNulls<Any>(11)
        args[0] = "spark_v1"
        args[1] = candidate.conversation
        args[2] = candidate.peer
        args[3] = ext()
        args[9] = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType), callback)
        val posted = MAIN.post(Safe.run("streak send") {
            try {
                if (!allowed.asBoolean) {
                    callback.beforeDispatchFailure()
                    return@run
                }
                if (!callback.dispatch.compareAndSet(0, 1)) return@run
                sendMethod.invoke(service, *args)
            } catch (_: IllegalAccessException) {
                callback.beforeDispatchFailure()
            } catch (_: IllegalArgumentException) {
                callback.beforeDispatchFailure()
            } catch (unknown: Throwable) {
                callback.done.countDown()
                RuntimeLog.log("send result unknown: ${unknown.javaClass.simpleName}")
            }
        })
        if (!posted) callback.beforeDispatchFailure()
        try {
            callback.done.await(45, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            if (callback.dispatch.compareAndSet(0, 2)) callback.retry = true
            callback.finished = true
        }
        val state = when {
            callback.confirmed -> DeliveryLedger.State.CONFIRMED
            callback.retry -> DeliveryLedger.State.RETRY
            else -> DeliveryLedger.State.UNKNOWN
        }
        ledger.finish(key, reservation, state, System.currentTimeMillis())
        return state.name
    }

    private inner class Receipt(
        val key: String,
        val attempt: DeliveryLedger.Record,
        val account: String,
        val conversation: String
    ) : InvocationHandler {
        val done = CountDownLatch(1)
        val dispatch = AtomicInteger()
        @Volatile var confirmed = false
        @Volatile var retry = false
        @Volatile var finished = false
        private var uuid: String? = null
        private var invalid = false

        @Synchronized
        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            if (method.declaringClass == Any::class.java) {
                if (method.name == "hashCode") return System.identityHashCode(proxy)
                if (method.name == "equals") return args != null && args.size == 1 && proxy === args[0]
                return "StreakReceipt"
            }
            try {
                if (args != null) {
                    for (arg in args) {
                        if (arg != null && messageType.isInstance(arg)) observe(arg)
                        else if (arg is List<*>) {
                            for (message in arg) {
                                if (message != null && messageType.isInstance(message)) observe(message)
                            }
                        }
                    }
                    if (args.size == 3) {
                        if (!confirmed) RuntimeLog.log("streak send failed: ${reason(args)}")
                        done.countDown()
                    }
                }
            } catch (_: Throwable) {
                invalid = true
                done.countDown()
            }
            return null
        }

        private fun reason(args: Array<Any?>): String {
            val out = StringBuilder()
            for (arg in args) {
                if (arg == null || messageType.isInstance(arg) || arg is List<*>) continue
                val text = arg.toString()
                if (out.isNotEmpty()) out.append(' ')
                out.append(if (text.length > 300) text.substring(0, 300) else text)
            }
            return if (out.isEmpty()) "no details" else out.toString()
        }

        @Throws(ReflectiveOperationException::class)
        private fun observe(message: Any) {
            if (invalid) return
            val actualConversation = StreakApi.method(messageType, "getConversationId").invoke(message)
            val sender = StreakApi.method(messageType, "getSender").invoke(message)
            val actualUuid = StreakApi.method(messageType, "getUuid").invoke(message)
            if (conversation != actualConversation || account != sender.toString() ||
                actualUuid !is String || actualUuid.isEmpty() || actualUuid.length > 256 ||
                (uuid != null && uuid != actualUuid)
            ) {
                invalid = true
                done.countDown()
                return
            }
            uuid = actualUuid
            val id = StreakApi.method(messageType, "getMsgId").invoke(message)
            val serverId = StreakPeerPolicy.validId(id.toString())
            if (serverId && StreakApi.method(messageType, "isSuccessStatus").invoke(message) == true) {
                confirmed = true
                done.countDown()
                if (finished) {
                    LATE.execute(Safe.run("streak send") {
                        try {
                            ledger.finish(key, attempt, DeliveryLedger.State.CONFIRMED, System.currentTimeMillis())
                        } catch (_: RuntimeException) {
                            RuntimeLog.log("late confirmation storage failed")
                        }
                    })
                }
            }
        }

        fun beforeDispatchFailure() {
            dispatch.set(2)
            retry = true
            done.countDown()
        }
    }

    private class PreferenceStore(private val preferences: SharedPreferences) : DeliveryLedger.Store {
        override fun read(key: String): DeliveryLedger.Record? {
            val saved = preferences.getString(key, null) ?: return null
            return try {
                val value = JSONObject(saved)
                if (value.getInt("schema") != 1) throw JSONException("Unknown ledger schema")
                if (!value.getString("day").matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) ||
                    !value.getString("window").matches(Regex("[0-9]+:[0-9]+")) ||
                    value.getString("token").isEmpty() || value.getInt("attempts") < 1 ||
                    value.getInt("attempts") > 3 || value.getLong("retryAt") < 0
                ) {
                    throw JSONException("Invalid delivery record")
                }
                DeliveryLedger.Record(
                    value.getString("day"),
                    value.getString("window"),
                    value.getString("token"),
                    DeliveryLedger.State.valueOf(value.getString("state")),
                    value.getInt("attempts"),
                    value.getLong("retryAt")
                )
            } catch (error: JSONException) {
                throw IllegalStateException("Unreadable delivery record; sending blocked", error)
            } catch (error: IllegalArgumentException) {
                throw IllegalStateException("Unreadable delivery record; sending blocked", error)
            }
        }

        override fun write(key: String, record: DeliveryLedger.Record): Boolean {
            return try {
                val value = JSONObject()
                    .put("schema", 1)
                    .put("day", record.day)
                    .put("window", record.window)
                    .put("token", record.token)
                    .put("state", record.state.name)
                    .put("attempts", record.attempts)
                    .put("retryAt", record.retryAt)
                preferences.edit().putString(key, value.toString()).commit()
            } catch (_: JSONException) {
                false
            }
        }
    }

    companion object {
        private val MAIN = Handler(Looper.getMainLooper())
        private val LATE = Executors.newSingleThreadExecutor()

        private fun ext(): Map<String, String> = hashMapOf(
            "a:src" to "action_bar:spark",
            "a:entrance_type" to "1",
            "a:process_id" to UUID.randomUUID().toString()
        )
    }
}
