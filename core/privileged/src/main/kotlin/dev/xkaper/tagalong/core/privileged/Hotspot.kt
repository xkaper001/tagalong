package dev.xkaper.tagalong.core.privileged

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Switches the user's own hotspot on or off through android.net.TetheringManager (Android 11 and later).
 * Runs only inside the Shizuku or root process, because Android refuses it to ordinary apps.
 * Phone makers change this part a lot, so the caller always checks the real state afterwards.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal object Hotspot {
    private const val WIFI = 0

    fun set(on: Boolean): Boolean = try {
        val manager = shellContext().getSystemService("tethering") ?: return false
        if (on) start(manager) else { manager.javaClass.getMethod("stopTethering", Int::class.javaPrimitiveType).invoke(manager, WIFI); true }
    } catch (_: Throwable) { false }

    private fun start(manager: Any): Boolean {
        val builder = Class.forName("android.net.TetheringManager\$TetheringRequest\$Builder").getConstructor(Int::class.javaPrimitiveType).newInstance(WIFI)
        val request = builder.javaClass.getMethod("build").invoke(builder)!!
        val callbackType = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
        val done = CountDownLatch(1)
        var started = false
        val callback = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { self, method, args ->
            when (method.name) {
                "onTetheringStarted" -> { started = true; done.countDown(); null }
                "onTetheringFailed" -> { done.countDown(); null }
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "StartTetheringCallback"
                else -> null
            }
        }
        manager.javaClass.getMethod("startTethering", request.javaClass, Executor::class.java, callbackType).invoke(manager, request, Executor { it.run() }, callback)
        done.await(8, TimeUnit.SECONDS)
        return started
    }

    /** The shell user may only act as the shell package. */
    private fun shellContext(): Context {
        if (Looper.getMainLooper() == null) @Suppress("DEPRECATION") Looper.prepareMainLooper()
        val threadClass = Class.forName("android.app.ActivityThread")
        val thread = threadClass.getMethod("currentActivityThread").invoke(null) ?: threadClass.getMethod("systemMain").invoke(null)
        val system = threadClass.getMethod("getSystemContext").invoke(thread) as Context
        return system.createPackageContext("com.android.shell", 0)
    }
}

/** Entry point for the root provider, started with app_process. Accepts "on" or "off" and nothing else. */
object HotspotMain {
    @JvmStatic fun main(args: Array<String>) {
        val ok = when (args.singleOrNull()) { "on" -> Hotspot.set(true); "off" -> Hotspot.set(false); else -> false }
        exitProcess(if (ok) 0 else 1)
    }
}
