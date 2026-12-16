package dev.engnotes

import android.animation.ValueAnimator
import android.app.*
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Params
import android.view.animation.PathInterpolator
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlin.math.*

class Bubble : Service(), LifecycleOwner, SavedStateRegistryOwner {
    private val state = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle get() = state
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val app get() = application as NotesApp
    private val overlayContext by lazy {
        val display = getSystemService(android.hardware.display.DisplayManager::class.java)!!.getDisplay(0)
        createDisplayContext(display).createWindowContext(Params.TYPE_APPLICATION_OVERLAY, null)
    }
    private val wm by lazy { overlayContext.getSystemService(WindowManager::class.java)!! }
    private val ops by lazy { getSystemService(AppOpsManager::class.java)!! }
    private lateinit var root: FrameLayout
    // Pointer X always increases from physical left, including on RTL devices.
    @android.annotation.SuppressLint("RtlHardcoded")
    private val params = Params(0, 0, Params.TYPE_APPLICATION_OVERLAY,
        Params.FLAG_NOT_TOUCH_MODAL or Params.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode = Params.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        softInputMode = Params.SOFT_INPUT_ADJUST_NOTHING
    }
    private var expanded by mutableStateOf(false)
    private val dock = Dock()
    private var ime = 0
    private var settleAnimator: ValueAnimator? = null
    private val gesture by lazy {
        ChipGesture(ViewConfiguration.get(overlayContext).scaledTouchSlop.toFloat(),
            ViewConfiguration.getLongPressTimeout().toLong(), ::place, ::settle, ::toggle)
    }

    private fun settle() {
        val from = params.x
        val area = bounds()
        dock.release(true, 0, 0, from + params.width / 2 - area.left, area.width())
        val to = if (dock.right) area.right - params.width else area.left
        settleAnimator?.cancel()
        if (to == from || !ValueAnimator.areAnimatorsEnabled()) return place()
        settleAnimator = ValueAnimator.ofInt(from, to).apply {
            duration = 180
            interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
            addUpdateListener { place(it.animatedValue as Int) }
            start()
        }
    }

    private fun resize() {
        settleAnimator?.cancel()
        if (gesture.active) {
            gesture.geometryChanged()
            place(params.x, params.y)
        } else place()
    }
    private val listener = AppOpsManager.OnOpChangedListener { _, _ ->
        mainExecutor.execute { if (!Settings.canDrawOverlays(this)) stopSelf() }
    }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        state.currentState = Lifecycle.State.CREATED
        ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop" || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (::root.isInitialized) return START_NOT_STICKY
        try {
            app.updateChannel()
            showNotification()
            app.refreshNotification = ::showNotification
            root = object : FrameLayout(overlayContext) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (expanded) return super.dispatchTouchEvent(event)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        settleAnimator?.cancel()
                        animate().cancel()
                        scaleX = 1f
                        scaleY = 1f
                        alpha = 1f
                        val actual = IntArray(2)
                        getLocationOnScreen(actual)
                        // Freeze the displayed frame, even during an interrupted settle.
                        place(actual[0], actual[1])
                    }
                    gesture.dispatch(event, params.x, params.y)
                    return true
                }
            }.apply {
                setViewTreeLifecycleOwner(this@Bubble)
                setViewTreeSavedStateRegistryOwner(this@Bubble)
                setOnApplyWindowInsetsListener { _, insets ->
                    // A window-relative IME overlap changes when this panel moves.
                    // Read the display inset so repositioning cannot feed back into it.
                    val bottom = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom
                    if (ime != bottom) {
                        ime = bottom
                        post { resize() }
                    }
                    insets
                }
                addView(ComposeView(overlayContext).apply {
                    setContent { app.Appearance { if (expanded) Panel() else Chip() } }
                }, FrameLayout.LayoutParams(Params.MATCH_PARENT, Params.MATCH_PARENT))
            }
            state.currentState = Lifecycle.State.RESUMED
            place()
            wm.addView(root, params)
            app.showDock = ::showDock
            app.running = true
        } catch (_: RuntimeException) { failed() }
        return START_NOT_STICKY
    }

    private fun showNotification() {
        val labels = app.language.resourcesFor(this)
        val stop = PendingIntent.getService(this, 0, Intent(this, Bubble::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "bubble")
            .setSmallIcon(R.drawable.mark).setContentTitle(labels.getString(R.string.active))
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, labels.getString(R.string.stop), stop).build()).build())
    }

    private fun failed() {
        app.problemId = R.string.failed
        stopSelf()
    }

    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private fun bounds(): android.graphics.Rect {
        val screen = wm.currentWindowMetrics
        val bars = screen.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val l = bars.left + dp(10)
        val r = screen.bounds.width() - bars.right - dp(10)
        val t = bars.top + dp(8)
        val b = screen.bounds.height() - max(bars.bottom, ime) - dp(8)
        return android.graphics.Rect(l, t, r, b)
    }

    private fun place(dragX: Int? = null, dragY: Int? = null) {
        if (!::root.isInitialized) return
        val area = bounds()
        val frame = dock.frame(area.left, area.top, area.right, area.bottom,
            dp(56), dp(352), dp(316), dragX, dragY)
        params.width = frame.width
        params.height = frame.height
        params.x = frame.x
        params.y = frame.y
        if (root.isAttachedToWindow) {
            try { wm.updateViewLayout(root, params) } catch (_: RuntimeException) { failed() }
        }
    }

    private fun toggle() {
        if (!Settings.canDrawOverlays(this)) return stopSelf()
        settleAnimator?.cancel()
        root.animate().cancel()
        dock.toggle()
        syncPanel()
    }

    private fun syncPanel() {
        expanded = dock.open
        params.flags = Params.FLAG_NOT_TOUCH_MODAL or if (expanded) 0 else Params.FLAG_NOT_FOCUSABLE
        if (!expanded) {
            root.clearFocus()
            root.windowInsetsController?.hide(WindowInsets.Type.ime())
        }
        place()
        if (ValueAnimator.areAnimatorsEnabled()) {
            root.pivotX = if (dock.right) params.width.toFloat() else 0f
            root.pivotY = dock.fraction * params.height
            root.scaleX = .88f
            root.scaleY = .88f
            root.alpha = .65f
            root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160)
                .setInterpolator(PathInterpolator(.2f, 0f, 0f, 1f)).start()
        } else {
            root.scaleX = 1f
            root.scaleY = 1f
            root.alpha = 1f
        }
    }

    @Composable
    private fun Chip() {
        val openLabel = stringResource(R.string.open)
        val switchLabel = stringResource(R.string.switch_side)
        Surface(Modifier.fillMaxSize().clearAndSetSemantics {
            role = Role.Button
            contentDescription = openLabel
            onClick { toggle(); true }
            customActions = listOf(CustomAccessibilityAction(switchLabel) {
                settleAnimator?.cancel()
                dock.right = !dock.right
                place()
                true
            })
        }, shape = androidx.compose.foundation.shape.CircleShape,
            color = MaterialTheme.colorScheme.primary) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.kipilu_cloud), null, Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }

    // Keep this same attached window and Dock throughout a full-screen visit.
    private fun showDock(visible: Boolean) {
        if (!Settings.canDrawOverlays(this)) return stopSelf()
        if (expanded) toggle()
        root.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    private fun openEditor() {
        if (!expanded || !app.running) return
        if (!Settings.canDrawOverlays(this)) return stopSelf()
        toggle()
        // Launch only from the explicit button while a visible chip is still present.
        // Hide the chip only once the activity actually resumes.
        try {
            startActivity(Intent(this, MainActivity::class.java)
                .setAction(MainActivity.OPEN_EDITOR)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: SecurityException) {
            app.problemId = R.string.failed
        }
    }

    @Composable
    private fun Panel() {
        NotesPanel(app, { stopSelf() }, ::toggle, ::openEditor) {
            // Keep the original foreground fallback for clipboard denial.
            toggle()
            startActivity(Intent(this@Bubble, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::root.isInitialized) resize()
    }

    override fun onDestroy() {
        settleAnimator?.cancel()
        ops.stopWatchingMode(listener)
        app.showDock = null
        app.refreshNotification = null
        app.running = false
        if (::root.isInitialized && root.isAttachedToWindow) wm.removeViewImmediate(root)
        state.currentState = Lifecycle.State.DESTROYED
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
