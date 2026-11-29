package expo.modules.shortsblocker

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class ShortsBlockerService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

  companion object {
    private const val TAG = "ShortsBlocker"
    private const val THROTTLE_MS = 300L
    private const val ACTION_COOLDOWN_MS = 800L
    private const val CAPTURE_THROTTLE_MS = 1000L
    private const val CAPTURE_NODE_CAP = 2000
    private const val CAPTURE_IDS_PER_PACKAGE_CAP = 1500
    private const val CAPTURE_FLUSH_DELAY_MS = 1500L
    private const val ESCALATE_AFTER = 3
    private const val ESCALATE_WINDOW_MS = 4000L

    @Volatile private var instance: ShortsBlockerService? = null

    /** Turns the running service off without WRITE_SECURE_SETTINGS. It can't turn itself back on. */
    fun disableRunning(): Boolean {
      val s = instance ?: return false
      s.disableSelf()
      return true
    }
  }

  private val handler = Handler(Looper.getMainLooper())
  private lateinit var prefs: SharedPreferences

  @Volatile private var masterEnabled = true
  @Volatile private var captureMode = false
  @Volatile private var autoPause = false
  @Volatile private var rulesByPackage: Map<String, List<BlockRule>> = emptyMap()

  private val lastCheckAt = HashMap<String, Long>()
  private val pendingCheck = HashSet<String>()
  private var lastActionAt = 0L

  private val lastCaptureAt = HashMap<String, Long>()
  private val captured = HashMap<String, MutableSet<String>>()
  private var captureFlushScheduled = false

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    prefs = BlockerPrefs.prefs(this)
    prefs.registerOnSharedPreferenceChangeListener(this)
    reloadAll()
    Watchdog.schedule(this)
    Log.i(TAG, "Service connected; ${rulesByPackage.size} packages watched")
  }

  override fun onDestroy() {
    if (instance === this) instance = null
    if (::prefs.isInitialized) {
      flushCaptured()
      prefs.unregisterOnSharedPreferenceChangeListener(this)
    }
    handler.removeCallbacksAndMessages(null)
    super.onDestroy()
  }

  override fun onInterrupt() {}

  // ---- prefs ----

  private fun reloadAll() {
    masterEnabled = prefs.getBoolean(BlockerPrefs.KEY_MASTER, true)
    captureMode = prefs.getBoolean(BlockerPrefs.KEY_CAPTURE, false)
    autoPause = prefs.getBoolean(BlockerPrefs.KEY_AUTO_PAUSE, false)
    reloadRules()
    loadCaptured()
  }

  private fun reloadRules() {
    val map = HashMap<String, MutableList<BlockRule>>()
    for (rule in BlockerPrefs.parseRules(prefs.getString(BlockerPrefs.KEY_RULES, null))) {
      if (!rule.enabled) continue
      for (pkg in rule.packages) map.getOrPut(pkg) { mutableListOf() }.add(rule)
    }
    rulesByPackage = map
  }

  private fun loadCaptured() {
    captured.clear()
    for ((pkg, ids) in BlockerPrefs.getCaptured(this)) captured[pkg] = ids.toMutableSet()
  }

  override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
    when (key) {
      BlockerPrefs.KEY_RULES -> reloadRules()
      BlockerPrefs.KEY_AUTO_PAUSE -> autoPause = prefs.getBoolean(BlockerPrefs.KEY_AUTO_PAUSE, false)
      BlockerPrefs.KEY_MASTER -> masterEnabled = prefs.getBoolean(BlockerPrefs.KEY_MASTER, true)
      BlockerPrefs.KEY_CAPTURE -> {
        captureMode = prefs.getBoolean(BlockerPrefs.KEY_CAPTURE, false)
        if (!captureMode) flushCaptured()
      }
      BlockerPrefs.KEY_CAPTURE_CLEARED_AT -> {
        captured.clear()
        lastCaptureAt.clear()
      }
      null -> reloadAll() // prefs cleared
    }
  }

  // ---- events ----

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null || !::prefs.isInitialized) return
    val pkg = event.packageName?.toString() ?: return
    if (pkg == packageName) return

    if (autoPause &&
      event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
      pkg in BlockerPrefs.PAYMENT_PACKAGES &&
      ServiceToggle.canManage(this) // without it we couldn't come back on
    ) {
      // Get out of the way before the payment app checks for accessibility services.
      if (ServiceToggle.pause(this, ServiceToggle.DEFAULT_PAUSE_MINUTES, pkg)) return
    }

    if (captureMode) maybeCapture(pkg)
    if (!masterEnabled) return
    if (rulesByPackage[pkg].isNullOrEmpty()) return

    val now = SystemClock.uptimeMillis()
    if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
      val last = lastCheckAt[pkg] ?: 0L
      if (now - last < THROTTLE_MS) {
        // Make sure the last event in a burst still gets looked at.
        if (pendingCheck.add(pkg)) {
          handler.postDelayed({
            pendingCheck.remove(pkg)
            lastCheckAt[pkg] = SystemClock.uptimeMillis()
            check(pkg)
          }, THROTTLE_MS - (now - last))
        }
        return
      }
    }
    lastCheckAt[pkg] = now
    check(pkg)
  }

  private fun check(pkg: String) {
    if (!masterEnabled) return
    val rules = rulesByPackage[pkg] ?: return
    val now = SystemClock.uptimeMillis()
    if (now - lastActionAt < ACTION_COOLDOWN_MS) return

    val root = try {
      rootInActiveWindow
    } catch (e: Exception) {
      null
    } ?: return
    // Only act on the app that's actually in front.
    if (root.packageName?.toString() != pkg) return

    for (rule in rules) {
      if (rule.blockWholeApp) {
        block(rule, GLOBAL_ACTION_HOME)
        return
      }
      if (matchesViewIds(root, pkg, rule) || matchesUrl(root, pkg, rule)) {
        block(rule, GLOBAL_ACTION_BACK)
        return
      }
    }
  }

  private fun fullId(pkg: String, id: String): String = if (id.contains(":id/")) id else "$pkg:id/$id"

  private fun matchesViewIds(root: AccessibilityNodeInfo, pkg: String, rule: BlockRule): Boolean {
    for (id in rule.viewIds) {
      val nodes = try {
        root.findAccessibilityNodeInfosByViewId(fullId(pkg, id))
      } catch (e: Exception) {
        null
      } ?: continue
      if (nodes.any { it.isVisibleToUser }) return true
    }
    // Jetpack Compose exposes testTags as bare resource ids ("ImmersiveVideo", no "pkg:id/"),
    // and findAccessibilityNodeInfosByViewId doesn't reach Compose's virtual nodes. Walk the tree.
    val bare = rule.viewIds.filterTo(HashSet()) { !it.contains(":id/") }
    return bare.isNotEmpty() && treeHasVisibleId(root, bare)
  }

  private fun treeHasVisibleId(root: AccessibilityNodeInfo, ids: Set<String>): Boolean {
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.add(root)
    var visited = 0
    while (queue.isNotEmpty() && visited < CAPTURE_NODE_CAP) {
      val node = queue.removeFirst()
      visited++
      val name = node.viewIdResourceName
      if (name != null && name in ids && node.isVisibleToUser) return true
      for (i in 0 until node.childCount) {
        val child = try {
          node.getChild(i)
        } catch (e: Exception) {
          null
        }
        if (child != null) queue.add(child)
      }
    }
    return false
  }

  private fun matchesUrl(root: AccessibilityNodeInfo, pkg: String, rule: BlockRule): Boolean {
    if (rule.urlBarIds.isEmpty() || rule.urlPatterns.isEmpty()) return false
    for (id in rule.urlBarIds) {
      val nodes = try {
        root.findAccessibilityNodeInfosByViewId(fullId(pkg, id))
      } catch (e: Exception) {
        null
      } ?: continue
      for (node in nodes) {
        // No isVisibleToUser check here: Chrome slides the toolbar off-screen while you scroll
        // or swipe, but the url bar node (and its text) stays in the tree.
        // Don't fight the user while they're typing in the address bar.
        if (node.isFocused) continue
        val text = node.text?.toString()?.lowercase() ?: continue
        // Browser addresses only go to logcat while capture mode is on (for debugging rules).
        if (captureMode && text != lastUrlText[pkg]) {
          lastUrlText[pkg] = text
          Log.i(TAG, "url[$pkg] $text (visible=${node.isVisibleToUser})")
        }
        if (rule.urlPatterns.any { urlMatches(text, it) }) return true
      }
    }
    return false
  }

  private val globCache = HashMap<String, Regex>()
  private val lastUrlText = HashMap<String, String>()

  // Plain substring, or a glob where `*` matches anything, e.g. "x.com/<star>/video/".
  private fun urlMatches(text: String, pattern: String): Boolean {
    if (!pattern.contains('*')) return text.contains(pattern)
    val re = globCache.getOrPut(pattern) {
      Regex(pattern.split('*').joinToString(".*") { Regex.escape(it) })
    }
    return re.containsMatchIn(text)
  }

  private val recentBlocks = HashMap<String, ArrayDeque<Long>>()

  private fun block(rule: BlockRule, requested: Int) {
    val now = SystemClock.uptimeMillis()
    lastActionAt = now
    // If Back keeps landing on more of the same (e.g. SPA history full of reels), go Home.
    val times = recentBlocks.getOrPut(rule.id) { ArrayDeque() }
    times.addLast(now)
    while (times.isNotEmpty() && now - times.first() > ESCALATE_WINDOW_MS) times.removeFirst()
    val action = if (requested == GLOBAL_ACTION_BACK && times.size >= ESCALATE_AFTER) {
      times.clear()
      GLOBAL_ACTION_HOME
    } else {
      requested
    }
    performGlobalAction(action)
    Log.i(TAG, "Blocked ${rule.id} (action=$action)")
    try {
      Toast.makeText(applicationContext, "Blocked: ${rule.label}", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
      // ignore
    }
    BlockerPrefs.incrementStat(this, rule.id)
  }

  // ---- capture mode ----

  private fun maybeCapture(pkg: String) {
    val now = SystemClock.uptimeMillis()
    if (now - (lastCaptureAt[pkg] ?: 0L) < CAPTURE_THROTTLE_MS) return
    lastCaptureAt[pkg] = now

    val root = try {
      rootInActiveWindow
    } catch (e: Exception) {
      null
    } ?: return
    val rootPkg = root.packageName?.toString() ?: return
    if (rootPkg == packageName) return

    val set = captured.getOrPut(rootPkg) { mutableSetOf() }
    val before = set.size
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.add(root)
    var visited = 0
    while (queue.isNotEmpty() && visited < CAPTURE_NODE_CAP && set.size < CAPTURE_IDS_PER_PACKAGE_CAP) {
      val node = queue.removeFirst()
      visited++
      node.viewIdResourceName?.let { set.add(it) }
      for (i in 0 until node.childCount) {
        val child = try {
          node.getChild(i)
        } catch (e: Exception) {
          null
        }
        if (child != null) queue.add(child)
      }
    }
    if (set.size != before) scheduleCaptureFlush()
  }

  private fun scheduleCaptureFlush() {
    if (captureFlushScheduled) return
    captureFlushScheduled = true
    handler.postDelayed({
      captureFlushScheduled = false
      flushCaptured()
    }, CAPTURE_FLUSH_DELAY_MS)
  }

  private fun flushCaptured() {
    if (!::prefs.isInitialized) return
    val o = JSONObject()
    for ((pkg, ids) in captured) {
      if (ids.isNotEmpty()) o.put(pkg, JSONArray(ids.sorted()))
    }
    prefs.edit().putString(BlockerPrefs.KEY_CAPTURED, o.toString()).apply()
  }
}
