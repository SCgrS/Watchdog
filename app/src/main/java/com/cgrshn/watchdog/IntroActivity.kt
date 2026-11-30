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
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The introduction: Three pages about what Watchdog watches, what it does and does not do, and how it checks. The last
 * page asks for the notification permission. It opens by itself the first time the app is opened (also after the update
 * that brought it), later from About › How Watchdog works. Not exported: Only the app opens it.
 *
 * Back, Next and Skip move through it. The pages can also be swiped. The back gesture goes to the previous page and
 * closes the introduction on the first one. The language can be chosen at the top left.
 */
class IntroActivity : Activity() {
    private lateinit var store: Store
    private lateinit var pages: List<View>
    private var page = 0

    /** An [OnBackInvokedCallback] on Android 13 and later, kept as [Any] so the class loads on Android 12 too. */
    private var backCallback: Any? = null

    /** The introduction is in the app's chosen language, like the main screen. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Localized.context(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_intro)
        store = Store(this)
        // Counted as seen as soon as it opens: If the user leaves halfway, it does not come back by itself. About opens
        // it again.
        store.introSeen = true
        pages = listOf(find(R.id.intro_page_1), find(R.id.intro_page_2), find(R.id.intro_page_3))
        applyInsets()
        buildDots()
        find<View>(R.id.intro_auto_blocker).visibility =
            if (SettingsReader.autoBlockerIsSystemApp(this)) View.VISIBLE else View.GONE

        showLanguage()
        find<View>(R.id.intro_skip).setOnClickListener { finish() }
        find<Button>(R.id.intro_back).setOnClickListener { go(page - 1) }
        find<Button>(R.id.intro_next).setOnClickListener { if (page == pages.lastIndex) finish() else go(page + 1) }
        find<Button>(R.id.intro_allow).setOnClickListener { allowNotifications() }
        setUpSwipe()
        if (Build.VERSION.SDK_INT >= 33) backCallback = OnBackInvokedCallback { go(page - 1) }

        show(savedInstanceState?.getInt(KEY_PAGE, 0) ?: 0, animate = false)
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the notification settings: The button turns into "Notifications are allowed".
        showNotificationState()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, page)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        showNotificationState()
    }

    /**
     * Android 12 only, where back still calls this. From Android 13 the back callback above handles it: The app targets
     * SDK 37, so back gestures no longer reach this method there.
     */
    @SuppressLint("GestureBackNavigation")
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        if (page > 0) go(page - 1) else super.onBackPressed()
    }

    /**
     * The language at the top left: The app opens in English the first time, so the language can be chosen before
     * reading. The same choice window as Settings › Language. After a choice, the visible notification is rewritten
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
        showNotificationState()
        updateBackCallback()
    }

    /** The back gesture goes to the previous page. On the first page no callback is set, so Android closes the screen. */
    private fun updateBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return
        val callback = backCallback as? OnBackInvokedCallback ?: return
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
        if (page > 0) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        }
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

    /** The last page shows the button while reminders cannot reach the user, and "Notifications are allowed" after. */
    private fun showNotificationState() {
        val allowed = Notifier.canReach(this)
        find<View>(R.id.intro_allow).visibility = if (allowed) View.GONE else View.VISIBLE
        find<View>(R.id.intro_allowed).visibility = if (allowed) View.VISIBLE else View.GONE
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

    private companion object {
        const val KEY_PAGE = "page"
        const val ANIMATION_MS = 200L
        const val DOT_DP = 8
        const val CURRENT_DOT_DP = 24
        const val SWIPE_DP = 64
    }
}
