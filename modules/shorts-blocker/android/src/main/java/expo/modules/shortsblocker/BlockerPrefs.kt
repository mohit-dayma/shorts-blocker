package expo.modules.shortsblocker

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Rule as stored in prefs (JSON written by the JS side). */
data class BlockRule(
  val id: String,
  val label: String,
  val packages: List<String>,
  val viewIds: List<String>,
  val blockWholeApp: Boolean,
  val urlBarIds: List<String>,
  val urlPatterns: List<String>,
  val enabled: Boolean
)

/** Shared storage between the Expo module (UI) and the accessibility service. Both run in the app process. */
object BlockerPrefs {
  const val FILE = "shorts_blocker"
  const val KEY_RULES = "rules"
  const val KEY_MASTER = "master_enabled"
  const val KEY_CAPTURE = "capture_mode"
  const val KEY_STATS = "stats"
  const val KEY_CAPTURED = "captured_ids"
  const val KEY_CAPTURE_CLEARED_AT = "captured_cleared_at"
  const val KEY_PAUSED_UNTIL = "paused_until"
  const val KEY_PAUSED_FOR = "paused_for"
  const val KEY_AUTO_PAUSE = "auto_pause_payments"
  const val KEY_KEEP_ON = "keep_service_on"

  /** Banking/UPI apps that refuse to run while a third-party accessibility service is on. */
  val PAYMENT_PACKAGES = setOf(
    "com.google.android.apps.nbu.paisa.user", // Google Pay
    "com.phonepe.app",
    "net.one97.paytm",
    "in.org.npci.upiapp", // BHIM
    "com.dreamplug.androidapp", // CRED
    "com.sbi.lotusintouch", // SBI YONO
    "com.csam.icici.bank.imobile",
    "com.snapwork.hdfc",
    "com.axis.mobile",
    "com.msf.kbank.mobile", // Kotak
    "com.fss.pnbpsp", // PNB
  )

  fun prefs(context: Context): SharedPreferences =
    context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

  fun parseRules(json: String?): List<BlockRule> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
      val arr = JSONArray(json)
      (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        BlockRule(
          id = o.optString("id"),
          label = o.optString("label", o.optString("id")),
          packages = o.optJSONArray("packages").toStringList(),
          viewIds = o.optJSONArray("viewIds").toStringList(),
          blockWholeApp = o.optBoolean("blockWholeApp", false),
          urlBarIds = o.optJSONArray("urlBarIds").toStringList(),
          urlPatterns = o.optJSONArray("urlPatterns").toStringList().map { it.lowercase() },
          enabled = o.optBoolean("enabled", true)
        )
      }
    } catch (e: Exception) {
      emptyList()
    }
  }

  fun getStats(context: Context): Map<String, Int> {
    val raw = prefs(context).getString(KEY_STATS, null) ?: return emptyMap()
    return try {
      val o = JSONObject(raw)
      o.keys().asSequence().associateWith { o.optInt(it, 0) }
    } catch (e: Exception) {
      emptyMap()
    }
  }

  @Synchronized
  fun incrementStat(context: Context, ruleId: String) {
    val p = prefs(context)
    val o = try {
      JSONObject(p.getString(KEY_STATS, null) ?: "{}")
    } catch (e: Exception) {
      JSONObject()
    }
    o.put(ruleId, o.optInt(ruleId, 0) + 1)
    p.edit().putString(KEY_STATS, o.toString()).apply()
  }

  fun getCaptured(context: Context): Map<String, List<String>> {
    val raw = prefs(context).getString(KEY_CAPTURED, null) ?: return emptyMap()
    return try {
      val o = JSONObject(raw)
      o.keys().asSequence().associateWith { o.optJSONArray(it).toStringList().sorted() }
    } catch (e: Exception) {
      emptyMap()
    }
  }

  private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optString(it, null)?.trim()?.takeIf { s -> s.isNotEmpty() } }
  }
}
