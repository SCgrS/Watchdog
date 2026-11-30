package com.cgrshn.watchdog

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The introduction: Three pages about what Watchdog watches, what it does and does not do, and how it checks. The last
 * page shows the three settings the reminders depend on in one card (notifications, battery, pausing), each opened with
 * a tap. It opens by itself the first time the app is opened (also after the update
 * that brought it), later from About › How Watchdog works. Not exported: Only the app opens it.
 *
 * Back, Next and Skip move through it. The pages can also be swiped. The back gesture goes to the previous page and
 * closes the introduction on the first one. The language can be chosen at the top left.
 *
 * It counts as seen only when the user leaves it: Skip, Get started, or back on the first page. If the app is closed
 * while it is open (swiped away from recent apps, or stopped by the system), it opens again on the next start.
 */
class IntroActivity : Activity() {
    private lateinit var store: Store
    private lateinit var pages: List<View>
    private var page = 0
    private val steps = mutableListOf<Pair<Step, View>>()

    /** The introduction is in the app's chosen language, like the main screen. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Localized.context(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_intro)
        store = Store(this)
        pages = listOf(find(R.id.intro_page_1), find(R.id.intro_page_2), find(R.id.intro_page_3))
        applyInsets()
        buildDots()
        find<View>(R.id.intro_auto_blocker).visibility =
            if (SettingsReader.autoBlockerIsSystemApp(this)) View.VISIBLE else View.GONE

        showLanguage()
        find<View>(R.id.intro_skip).setOnClickListener { close() }
        find<Button>(R.id.intro_back).setOnClickListener { go(page - 1) }
        find<Button>(R.id.intro_next).setOnClickListener { if (page == pages.lastIndex) close() else go(page + 1) }
        buildSteps()
        setUpSwipe()
        // Back goes one page back, and on the first page leaves the introduction as seen.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }

        show(savedInstanceState?.getInt(KEY_PAGE, 0) ?: 0, animate = false)
    }

    override fun onResume() {
        super.onResume()
        // Coming back from a settings page: The step turns green when it is done.
        showSteps()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, page)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        showSteps()
    }

    /**
     * Android 12 only, where back still calls this. From Android 13 the back callback above handles it: The app targets
     * SDK 37, so back gestures no longer reach this method there.
     */
    @SuppressLint("GestureBackNavigation")
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        back()
    }

    private fun back() {
        if (page > 0) go(page - 1) else close()
    }

    /** Leaving the introduction on purpose: Only now it counts as seen. */
    private fun close() {
        store.introSeen = true
        finish()
    }

    /**
     * The language at the top left: The app opens in the phone's language (English if the app does not have it), and
     * the language can be changed before reading. The same choice window as Settings › Language. After a choice, the visible notification is rewritten
     * silently in the new language and the introduction is rebuilt in it on the same page. The main screen below
     * follows when it comes back ([MainActivity.onResume]).
     */
    private fun showLanguage() {
        val current = store.language
        find<TextView>(R.id.intro_language).apply {
            text = current.displayName
            contentDescription = "${getString(R.string.language)}, ${current.displayName}"
            setOnClickListener {
                val languages = Language.entries
                ChoiceDialog.show(
                    this@IntroActivity,
                    title = R.string.language,
                    subtitle = R.string.language_description,
                    options = languages.map { it.displayName },
                    selected = languages.indexOf(current),
                ) { index ->
                    store.language = languages[index]
                    Notifier.rewrite(this@IntroActivity, Checker.check(this@IntroActivity, Trigger.SOFT))
                    recreate()
                }
            }
        }
    }

    private fun go(index: Int) {
        if (index < 0 || index > pages.lastIndex || index == page) return
        show(index, animate = true)
    }

    private fun show(index: Int, animate: Boolean) {
        val forward = index > page
        page = index.coerceIn(0, pages.lastIndex)
        pages.forEachIndexed { i, view -> view.visibility = if (i == page) View.VISIBLE else View.GONE }
        val current = pages[page]
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            current.alpha = 0f
            current.translationX = dp(if (forward) 24 else -24).toFloat()
            current.animate().alpha(1f).translationX(0f).setDuration(ANIMATION_MS).start()
        }
        find<ScrollView>(R.id.intro_scroll).scrollTo(0, 0)
        find<View>(R.id.intro_back).visibility = if (page == 0) View.GONE else View.VISIBLE
        find<Button>(R.id.intro_next).setText(if (page == pages.lastIndex) R.string.intro_start else R.string.intro_next)
        // On the last page Get started does the same as Skip.
        find<View>(R.id.intro_skip).visibility = if (page == pages.lastIndex) View.INVISIBLE else View.VISIBLE
        showDots()
        showSteps()
    }

    private fun buildDots() {
        val container = find<LinearLayout>(R.id.intro_dots)
        repeat(pages.size) {
            val dot = View(this)
            dot.setBackgroundResource(R.drawable.intro_dot)
            dot.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val params = LinearLayout.LayoutParams(dp(DOT_DP), dp(DOT_DP))
            params.marginStart = dp(4)
            params.marginEnd = dp(4)
            container.addView(dot, params)
        }
    }

    /** The current page's dot is wider and in the Check button's vermilion. Screen readers read "Page 1 of 3". */
    private fun showDots() {
        val container = find<LinearLayout>(R.id.intro_dots)
        for (i in 0 until container.childCount) {
            val dot = container.getChildAt(i)
            val current = i == page
            val params = dot.layoutParams as LinearLayout.LayoutParams
            params.width = dp(if (current) CURRENT_DOT_DP else DOT_DP)
            dot.layoutParams = params
            dot.backgroundTintList =
                ColorStateList.valueOf(getColor(if (current) R.color.brand_button else R.color.divider_strong))
        }
        container.contentDescription = getString(R.string.intro_page, page + 1, pages.size)
    }

    /** The touch listener only watches for a sideways swipe and lets the scroll view handle the touch as before. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setUpSwipe() {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.x - start.x
                val dy = e2.y - start.y
                if (abs(dx) < dp(SWIPE_DP) || abs(dx) < abs(dy) * 1.5f) return false
                go(if (dx < 0) page + 1 else page - 1)
                return true
            }
        })
        find<View>(R.id.intro_scroll).setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            false
        }
    }

    /**
     * The steps of the last page, in the owner's order: Notifications, battery Unrestricted, and Manage app if unused
     * turned off. The same checks as the main screen's warnings. A tap opens the step's permission question or settings
     * page, also when the step is done.
     */
    private fun buildSteps() {
        val container = find<LinearLayout>(R.id.intro_steps)
        val inflater = LayoutInflater.from(this)
        val list = listOf(
            Step(R.drawable.ic_notifications, R.string.step_notifications, R.string.step_notifications_todo,
                R.string.step_notifications_done, { Notifier.canReach(this) }, { allowNotifications() }),
            Step(R.drawable.ic_battery, R.string.step_battery, R.string.step_battery_todo, R.string.step_battery_done,
                { Readiness.batteryUnrestricted(this) }, { SettingsPages.open(this, Page.BATTERY) }),
            Step(R.drawable.ic_hourglass, R.string.step_unused, R.string.step_unused_todo, R.string.step_unused_done,
                { !Readiness.canBePaused(this) }, { SettingsPages.open(this, Page.PAUSE) }),
        )
        list.forEachIndexed { index, step ->
            if (index > 0) {
                val divider = View(this)
                divider.setBackgroundColor(getColor(R.color.divider))
                val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                params.marginStart = dp(DIVIDER_START_DP)
                container.addView(divider, params)
            }
            val row = inflater.inflate(R.layout.row_intro_step, container, false)
            row.findViewById<ImageView>(R.id.step_icon).setImageResource(step.icon)
            row.findViewById<TextView>(R.id.step_name).setText(step.name)
            row.setOnClickListener { step.open() }
            row.tag = TileColumn.EQUAL
            container.addView(row)
            steps += step to row
        }
    }

    /** Amber while a step is to do, green with a check when it is done. */
    private fun showSteps() {
        for ((step, row) in steps) {
            val done = step.isDone()
            val state = row.findViewById<TextView>(R.id.step_state)
            state.setText(if (done) step.done else step.todo)
            state.setTextColor(getColor(if (done) R.color.safe_text else R.color.risk_text))
            row.findViewById<ImageView>(R.id.step_mark).apply {
                setImageResource(if (done) R.drawable.ic_check else R.drawable.ic_chevron)
                imageTintList = ColorStateList.valueOf(getColor(if (done) R.color.safe_text else R.color.text_muted))
            }
            row.contentDescription = "${getString(step.name)}, ${state.text}"
        }
    }

    /**
     * Android asks once (and again while it still allows asking). After that, or when notifications were turned off in
     * the settings, the app's notification settings open.
     */
    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            val needed = checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
            if (needed && (!store.notificationPermissionAsked || shouldShowRequestPermissionRationale(permission))) {
                store.notificationPermissionAsked = true
                requestPermissions(arrayOf(permission), 1)
                return
            }
        }
        SettingsPages.open(this, Page.NOTIFICATIONS)
    }

    /** The introduction fills the screen edge to edge, the buttons end above the navigation bar. */
    private fun applyInsets() {
        find<View>(R.id.intro_root).setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun <T : View> find(id: Int): T = findViewById(id)

    private class Step(
        val icon: Int,
        val name: Int,
        val todo: Int,
        val done: Int,
        val isDone: () -> Boolean,
        val open: () -> Unit,
    )

    private companion object {
        const val KEY_PAGE = "page"
        const val ANIMATION_MS = 200L
        const val DOT_DP = 8
        const val CURRENT_DOT_DP = 24
        const val SWIPE_DP = 64
        const val DIVIDER_START_DP = 68
    }
}
