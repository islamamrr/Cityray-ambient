package dev.carapps.rules

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import dev.carapps.car.CarDecode
import dev.carapps.car.CarSensor
import dev.carapps.car.EcarxCar

/**
 * Runs the rules in the background.
 *
 * - Watches gear and ignition through carlib's [EcarxCar] (read-only).
 * - Watches touches with [TouchWatcher] to know how long the screen has been idle.
 * - Opens apps when a rule fires.
 *
 * It is a foreground service so Android is less likely to kill it, a boot receiver starts it,
 * and a 15-minute alarm restarts it if something (ECARX's memory cleaner, for example) killed it.
 */
class RulesService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: RuleStore
    private lateinit var engine: RuleEngine
    private lateinit var touch: TouchWatcher
    private var car: EcarxCar? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var ticksWithoutWatcher = 0
    private var watcherLogged = false

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "rules") {
            engine.rules = store.load()
            RulesLog.add("Rules reloaded")
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            main.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        store = RuleStore(this)
        val now = SystemClock.elapsedRealtime()
        val ecarx = EcarxCar(this)
        engine = RuleEngine(
            rules = store.load(),
            now = now,
            carPresent = ecarx.isAvailable,
            // The head unit boots when the car is switched on, so an "on" reading in the first
            // 3 minutes after boot counts as the car switching on.
            bootGraceUntil = BOOT_GRACE_MS,
        )
        store.registerListener(prefsListener)

        touch = TouchWatcher(this) { engine.onTouch(SystemClock.elapsedRealtime()) }
        startTouchWatcher()

        // A screen turning on counts as activity, so the idle timer restarts after a wake-up.
        screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                engine.onTouch(SystemClock.elapsedRealtime())
            }
        }.also { registerReceiver(it, IntentFilter(Intent.ACTION_SCREEN_ON)) }

        car = ecarx
        startCar(ecarx)

        RulesStatus.running = true
        RulesLog.add("Service started" + if (!ecarx.isAvailable) " (no car API: phone mode)" else "")
        main.post(ticker)
        scheduleKeepAlive(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TEST -> {
                val pkg = intent.getStringExtra(EXTRA_PKG)
                val delay = intent.getIntExtra(EXTRA_DELAY, 10)
                if (pkg != null) {
                    RulesLog.add("Test: opening ${Apps.label(this, pkg)} in $delay s from the background")
                    main.postDelayed({ open(pkg, "Test") }, delay * 1000L)
                }
            }
            ACTION_REFRESH -> startTouchWatcher()
        }
        if (!store.serviceOn) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        store.unregisterListener(prefsListener)
        touch.stop()
        car?.stop()
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        RulesStatus.running = false
        RulesStatus.touchWatcher = false
        RulesLog.add("Service stopped")
        super.onDestroy()
    }

    private fun startTouchWatcher() {
        val ok = touch.start()
        if (ok != RulesStatus.touchWatcher || !watcherLogged) {
            watcherLogged = true
            RulesLog.add(if (ok) "Touch watcher on" else "Touch watcher off: grant \"draw over other apps\"")
        }
        RulesStatus.touchWatcher = ok
    }

    private fun startCar(ecarx: EcarxCar) {
        if (!ecarx.isAvailable) {
            RulesStatus.carConnected = false
            RulesStatus.carError = "No ECARX car API on this device"
            return
        }
        val ok = ecarx.start(object : EcarxCar.Listener {
            override fun onConnectionChanged(connected: Boolean) {
                RulesStatus.carConnected = connected
                RulesLog.add(if (connected) "Car connected" else "Car disconnected")
            }

            override fun onEventChanged(sensorId: Int, event: Int) {
                when (sensorId) {
                    CarSensor.GEAR.id -> onGear(CarDecode.gear(event))
                    CarSensor.IGNITION.id -> onIgnition(CarDecode.ignition(event))
                }
            }
        }, listOf(CarSensor.GEAR.id, CarSensor.IGNITION.id))
        RulesStatus.carConnected = ok
        RulesStatus.carError = ecarx.lastError
        if (!ok) {
            RulesLog.add("Car API failed: ${ecarx.lastError}. Retrying in 30 s")
            main.postDelayed({ startCar(ecarx) }, 30_000)
            return
        }
        // Read the current values once, since events only come on change (or at ~10 Hz).
        ecarx.latestEvent(CarSensor.GEAR.id)?.let { onGear(CarDecode.gear(it)) }
        ecarx.latestEvent(CarSensor.IGNITION.id)?.let { onIgnition(CarDecode.ignition(it)) }
    }

    private fun onGear(g: CarDecode.Gear) {
        val before = engine.gear
        val fired = engine.onGear(g, SystemClock.elapsedRealtime())
        if (g != before) {
            RulesStatus.gear = g.name
            RulesLog.add("Gear ${before.name} → ${g.name}")
        }
        fired.forEach { run(it, "gear ${g.name}") }
    }

    private fun onIgnition(i: CarDecode.Ignition) {
        val before = engine.ignition
        val fired = engine.onIgnition(i, SystemClock.elapsedRealtime())
        if (i != before) {
            RulesStatus.ignition = i.name
            RulesLog.add("Ignition ${before?.name ?: "?"} → ${i.name}")
        }
        fired.forEach { run(it, "car switched on") }
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val fg = Apps.foreground(this)
        RulesStatus.foreground = fg
        RulesStatus.idleSeconds = engine.idleMillis(now) / 1000
        if (!touch.isAttached) {
            // Permission may have been granted since; try again now and then.
            if (++ticksWithoutWatcher % 30 == 0) startTouchWatcher()
            // Without the watcher we can't tell idle from busy, so idle rules stay quiet.
            return
        }
        engine.tick(now, fg).forEach { run(it, "idle ${engine.idleMillis(now) / 1000} s") }
    }

    private fun run(rule: Rule, why: String) {
        val name = Apps.label(this, rule.targetPackage)
        if (rule.delaySeconds <= 0) {
            open(rule.targetPackage, why, rule.pressPlay)
            return
        }
        RulesLog.add("Rule ($why): opening $name in ${rule.delaySeconds} s")
        main.postDelayed({
            val current = engine.rules.firstOrNull { it.id == rule.id } ?: return@postDelayed
            if (!engine.stillValid(current, Apps.foreground(this))) {
                RulesLog.add("Skipped $name: condition no longer holds")
                return@postDelayed
            }
            open(current.targetPackage, why, current.pressPlay)
        }, rule.delaySeconds * 1000L)
    }

    private fun open(pkg: String, why: String, pressPlay: Boolean = false) {
        val name = Apps.label(this, pkg)
        val err = Apps.open(this, pkg)
        if (err != null) {
            RulesLog.add("Could not open $name ($why): $err")
            return
        }
        RulesLog.add("Opened $name ($why)" + if (!android.provider.Settings.canDrawOverlays(this))
            ". Without \"draw over other apps\" Android may have blocked it" else "")
        if (pressPlay) main.postDelayed({ Apps.pressPlay(this); RulesLog.add("Pressed Play") }, 2500)
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Car Rules running", NotificationManager.IMPORTANCE_MIN)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Car Rules is watching")
            .setContentText("Idle screen and gear rules")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(1, n)
    }

    companion object {
        private const val CHANNEL = "rules"
        private const val TICK_MS = 1000L
        private const val BOOT_GRACE_MS = 3 * 60_000L
        const val ACTION_TEST = "dev.carapps.rules.TEST"
        const val ACTION_REFRESH = "dev.carapps.rules.REFRESH"
        const val ACTION_KEEPALIVE = "dev.carapps.rules.KEEPALIVE"
        const val EXTRA_PKG = "pkg"
        const val EXTRA_DELAY = "delay"

        fun start(ctx: Context, action: String? = null, extras: Intent.() -> Unit = {}) {
            val i = Intent(ctx, RulesService::class.java).setAction(action).apply(extras)
            runCatching { ctx.startForegroundService(i) }
                .onFailure { RulesLog.add("Could not start service: ${it.message}") }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, RulesService::class.java))
        }

        /** Restarts the service every ~15 minutes in case it was killed. */
        fun scheduleKeepAlive(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                ctx, 0, Intent(ctx, BootReceiver::class.java).setAction(ACTION_KEEPALIVE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                pi,
            )
        }
    }
}
