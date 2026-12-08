package com.bitfactory.slopswipekeyboard

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Thin wrapper over Firebase Crashlytics so the rest of the app never touches Firebase directly and keeps working
 * when Firebase is not configured (no app/google-services.json at build time).
 *
 * PRIVACY: this is a keyboard. NEVER pass typed text, swiped words, user-dictionary words or editor contents to
 * anything in here: only counts, timings and technical state.
 */
object CrashReporter {
    private const val TAG = "CrashReporter"
    @Volatile private var crashlytics: FirebaseCrashlytics? = null
    private var slowReported = false

    val isActive: Boolean get() = crashlytics != null
    val statusText: String
        get() = when {
            !BuildConfig.FIREBASE_CONFIGURED -> "ไม่ได้ตั้งค่า (ไม่พบ app/google-services.json ตอน build)"
            crashlytics == null -> "ตั้งค่าไว้แต่เริ่มต้นไม่สำเร็จ (ดู logcat tag $TAG)"
            else -> "ทำงานอยู่ (Crashlytics)"
        }

    fun init(context: Context) {
        if (!BuildConfig.FIREBASE_CONFIGURED) { Log.i(TAG, "Firebase not configured; crash reporting disabled"); return }
        try {
            if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context)
            val c = FirebaseCrashlytics.getInstance()
            c.setCrashlyticsCollectionEnabled(true)
            c.setCustomKey("app_version", BuildConfig.VERSION_NAME)
            c.setCustomKey("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            c.setCustomKey("sdk_int", Build.VERSION.SDK_INT)
            c.setCustomKey("max_heap_mb", (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt())
            val tester = Prefs(context).testerName
            if (tester.isNotBlank()) c.setUserId(tester)
            crashlytics = c
        } catch (t: Throwable) {
            Log.w(TAG, "Crashlytics init failed", t)
        }
    }

    fun setTester(name: String) { crashlytics?.setUserId(name) }
    fun key(k: String, v: String) { crashlytics?.setCustomKey(k, v) }
    fun key(k: String, v: Int) { crashlytics?.setCustomKey(k, v) }
    fun key(k: String, v: Long) { crashlytics?.setCustomKey(k, v) }
    fun key(k: String, v: Boolean) { crashlytics?.setCustomKey(k, v) }

    /** Breadcrumb shown in the crash report timeline. Technical events only, never typed text. */
    fun log(msg: String) { crashlytics?.log(msg); Log.d(TAG, msg) }

    /** Caught exception -> a non-fatal issue in the console. */
    fun nonFatal(t: Throwable, where: String) {
        Log.w(TAG, "non-fatal in $where", t)
        crashlytics?.let { it.log("non-fatal in $where"); it.recordException(t) }
    }

    /** Reports at most one 'slow decode' non-fatal per process so a slow device doesn't flood the console. */
    fun slowDecode(ms: Long, points: Int, candidates: Int) {
        if (slowReported) return
        slowReported = true
        nonFatal(IllegalStateException("slow swipe decode: ${ms}ms, points=$points, candidates=$candidates"), "decode")
    }

    /** For the settings screen: proves the pipeline works end to end. */
    fun sendTestNonFatal() = nonFatal(RuntimeException("Test non-fatal from settings screen"), "settings-test")

    fun forceCrash(): Nothing {
        log("deliberate test crash from settings screen")
        throw RuntimeException("Test crash from settings screen")
    }
}
