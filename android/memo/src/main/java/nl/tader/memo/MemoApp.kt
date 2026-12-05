package nl.tader.memo

import android.content.Intent
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import nl.tader.toolkit.*
import java.io.File
import java.util.concurrent.Executors

class MemoApp : EpocApp {
 override val name = "Memo"
 override fun create(host: EpocHost): View { val view = MemoWorkspace(host); host.commands(emptyList()); return host.shell(name, view, view.railCommands(), view) }
}

internal class MemoWorkspace(private val host: EpocHost) : LinearLayout(host.activity), EpocCommandProvider, EpocStatusProvider {
 private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
 private fun t(en: String, nl: String) = UiStyle.label(en, nl)
 private val main = Handler(Looper.getMainLooper())
 private val io = Executors.newSingleThreadExecutor()
 private var files = emptyList<File>()
 private var selected = -1
 private var player: MediaPlayer? = null
 private var playing: File? = null
 private var playGeneration = 0L
 private val heading = TextView(context).apply { textSize = 20f; setTypeface(null, android.graphics.Typeface.BOLD); UiStyle.bindText(this) }
 private val detail = TextView(context).apply { textSize = 13f; UiStyle.bindText(this) }
 private val empty = TextView(context).apply { textSize = 15f; gravity = Gravity.CENTER; UiStyle.bindText(this) }
 private val adapter = object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_activated_1, mutableListOf()) {
  override fun getView(position: Int, recycled: View?, parent: android.view.ViewGroup): View {
   val view = super.getView(position, recycled, parent) as TextView; UiStyle.bindText(view)
   UiStyle.watch(view, "memo-selection") {
    val t = UiStyle.current(); val bg = android.graphics.drawable.StateListDrawable()
    for (state in arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed))) bg.addState(state, android.graphics.drawable.ColorDrawable(t.selection))
    bg.addState(intArrayOf(), android.graphics.drawable.ColorDrawable(t.paper)); view.background = bg
   }; return view
  }
 }
 private val list = ListView(context).apply {
  adapter = this@MemoWorkspace.adapter; choiceMode = ListView.CHOICE_MODE_SINGLE; selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
  setOnItemClickListener { _, _, position, _ -> selected = position; playSelected() }
  setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
   override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
   override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { selected = position; refreshCommands() }
  })
 }
 private val statusListener: (MemoStatus.State) -> Unit = { update(it); if (it.phase == MemoStatus.Phase.IDLE || it.phase == MemoStatus.Phase.ERROR) refreshList() }
 private val ticker = object : Runnable { override fun run() { update(MemoStatus.state); if (MemoStatus.state.phase == MemoStatus.Phase.RECORDING) main.postDelayed(this, 1000) } }
 private fun cmd(label: String, id: String, key: Int = 0, shortcut: String? = null, enabled: (() -> Boolean)? = null, action: () -> Unit) = EpocCommand(label, id = id, group = "Memo", shortcutKey = key, shortcutLabel = shortcut, enabledNow = enabled, action = action)
 private val record = cmd("Opname starten / stoppen", "memo.record", KeyEvent.KEYCODE_R, "Ctrl+R", enabled = { MemoStatus.state.phase !in listOf(MemoStatus.Phase.STARTING, MemoStatus.Phase.STOPPING) }) { toggle() }
 private val play = cmd("Afspelen / stoppen", "memo.play", KeyEvent.KEYCODE_P, "Ctrl+P", enabled = { selected in files.indices }) { playSelected() }
 private val delete = cmd("Verwijderen", "memo.delete", KeyEvent.KEYCODE_D, "Ctrl+D", enabled = { selected in files.indices }) { deleteSelected() }
 private val setup = cmd("Zijknop instellen", "memo.side") { setupSideButton() }
 private val disableSide = cmd("Zijknop uitschakelen", "memo.side.disable", enabled = { context.getSharedPreferences("memo-settings", 0).getBoolean("side-button", false) }) {
  context.getSharedPreferences("memo-settings", 0).edit().putBoolean("side-button", false).apply()
  context.packageManager.setComponentEnabledSetting(android.content.ComponentName(context, "nl.tader.memo.MemoVoiceSearchActivity"), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
  EpocNotifications.show(context, t("Side button disabled. You can restore your assistant in Android settings.", "Zijknop uitgeschakeld. Je kunt je assistent herstellen in de Android-instellingen."), key = "memo-side", app = "Memo")
  refreshCommands(); update(MemoStatus.state)
 }
 init {
  orientation = VERTICAL; UiStyle.bindSurface(this)
  val top = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)); UiStyle.watch(this, "memo-top") { setBackgroundColor(UiStyle.current().surface) } }
  top.addView(heading); top.addView(detail, LayoutParams(-1, -2).apply { topMargin = dp(3) }); addView(top, LayoutParams(-1, -2))
  val section = TextView(context).apply { text = t("RECORDINGS", "OPNAMEN"); textSize = 11f; setPadding(dp(16), dp(12), dp(16), dp(6)); UiStyle.bindText(this) }
  Ui.watch(section, "memo-recordings-locale") { section.text = t("RECORDINGS", "OPNAMEN") }
  addView(section, LayoutParams(-1, -2))
  val frame = android.widget.FrameLayout(context); frame.addView(list); frame.addView(empty); list.emptyView = empty; addView(frame, LayoutParams(-1, 0, 1f))
  Ui.watch(this, "memo-locale") { update(MemoStatus.state); if (isAttachedToWindow) refreshList() }
  update(MemoStatus.state)
 }
 override fun onAttachedToWindow() { super.onAttachedToWindow(); MemoStatus.observe(statusListener); refreshList(); post { list.requestFocus() } }
 override fun onDetachedFromWindow() { MemoStatus.remove(statusListener); main.removeCallbacks(ticker); stopPlayer(); super.onDetachedFromWindow() }
 private fun update(state: MemoStatus.State) {
  main.removeCallbacks(ticker)
  when (state.phase) {
   MemoStatus.Phase.RECORDING -> { val seconds = ((SystemClock.elapsedRealtime() - state.startedAt) / 1000).coerceAtLeast(0); heading.text = t("Recording", "Opname bezig") + "  %02d:%02d".format(seconds / 60, seconds % 60); detail.text = if (sideButtonReady()) t("Ctrl+R or the side button stops and saves.", "Ctrl+R of de zijknop stopt en bewaart.") else t("Ctrl+R stops and saves.", "Ctrl+R stopt en bewaart."); main.postDelayed(ticker, 1000) }
   MemoStatus.Phase.STARTING -> { heading.text = t("Starting…", "Opname starten…"); detail.text = "" }
   MemoStatus.Phase.STOPPING -> { heading.text = t("Saving…", "Bewaren…"); detail.text = "" }
   MemoStatus.Phase.ERROR -> { heading.text = t("Recording unavailable", "Opname niet beschikbaar"); detail.text = if (state.error in setOf("record_interrupted", "record_save_failed")) t("An interrupted file was kept in the list.", "Een onderbroken bestand is in de lijst bewaard.") else t("Check microphone access and available storage, then try again.", "Controleer microfoontoegang en opslagruimte en probeer opnieuw.") }
   else -> { heading.text = t("Ready to record", "Klaar voor opname"); detail.text = if (playing != null) t("Playing recording · Ctrl+P stops playback.", "Opname afspelen · Ctrl+P stopt het afspelen.") else t("Ctrl+R starts a voice memo.", "Ctrl+R start een spraakmemo.") }
  }
  empty.text = t("No recordings yet", "Nog geen opnamen")
  refreshCommands()
 }
 private fun refreshCommands() { generateSequence(parent) { it.parent }.filterIsInstance<EpocShell>().firstOrNull()?.update() }
 private fun sideButtonReady(): Boolean {
  val chosen = android.provider.Settings.Secure.getString(context.contentResolver, "assistant") ?: return false
  return context.getSharedPreferences("memo-settings", 0).getBoolean("side-button", false) && android.content.ComponentName.unflattenFromString(chosen) == android.content.ComponentName(context, MemoAssistActivity::class.java)
 }
 private fun refreshList() {
  val old = files.getOrNull(selected)?.name
  io.execute { val next = MemoFiles.recordings(context); main.post { if (!isAttachedToWindow) return@post
   files = next; selected = next.indexOfFirst { it.name == old }.takeIf { it >= 0 } ?: if (next.isEmpty()) -1 else 0
   adapter.clear(); adapter.addAll(next.map { file ->
    val time = file.name.substringBefore('-').toLongOrNull() ?: file.lastModified()
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.MEDIUM, Ui.locale()).format(java.util.Date(time)) + if (file.name.endsWith(".partial")) t(" · interrupted", " · onderbroken") else ""
   }); adapter.notifyDataSetChanged(); if (selected >= 0) { list.setItemChecked(selected, true); list.setSelection(selected) }; refreshCommands()
  } }
 }
 private fun toggle() {
  stopPlayer()
  if (MemoStatus.state.phase == MemoStatus.Phase.RECORDING) try { MemoRecordingService.toggle(context) } catch (_: Exception) { MemoAlerts.failure(context, "foreground_unavailable") }
  else context.startActivity(Intent(context, MemoPermissionActivity::class.java))
 }
 private fun playSelected() {
  val file = files.getOrNull(selected) ?: return
  if (playing == file) { stopPlayer(); return }
  stopPlayer()
  val generation = ++playGeneration; playing = file; update(MemoStatus.state)
  io.execute {
   val next = MediaPlayer()
   try { next.setDataSource(file.absolutePath); main.post {
    if (generation != playGeneration || !isAttachedToWindow) { next.release(); return@post }
    try {
     player = next
     next.setOnPreparedListener { if (player === it) it.start() }
     next.setOnCompletionListener { if (player === it) stopPlayer() }
     next.setOnErrorListener { failed, _, _ -> if (player === failed) { stopPlayer(); playbackError() }; true }
     next.prepareAsync()
    } catch (_: Exception) { stopPlayer(); playbackError() }
   } } catch (_: Exception) { next.release(); main.post { if (generation == playGeneration) { stopPlayer(); playbackError() } } }
  }
 }
 private fun playbackError() { EpocNotifications.show(context, t("Could not play this recording.", "Deze opname kan niet worden afgespeeld."), key = "memo-play", app = "Memo") }
 private fun stopPlayer() { playGeneration++; try { player?.release() } catch (_: Exception) {}; player = null; playing = null; if (isAttachedToWindow) update(MemoStatus.state) }
 private fun deleteSelected() {
  val file = files.getOrNull(selected) ?: return
  EpocDialogBuilder(context).titleUi { t("Delete recording?", "Opname verwijderen?") }.messageUi { t("This cannot be undone.", "Dit kan niet ongedaan worden gemaakt.") }
   .negativeUi("Annuleren", null).positiveUi("Verwijderen") { _, _ -> if (playing == file) stopPlayer(); io.execute { val ok = file.delete(); main.post { if (!ok) EpocNotifications.show(context, t("Could not delete the recording.", "Opname kon niet worden verwijderd."), key = "memo-delete", app = "Memo"); refreshList() } } }.showUi()
 }
 private fun setupSideButton() {
  EpocDialogBuilder(context).titleUi { t("Set up side button", "Zijknop instellen") }
   .messageUi { t("Experimental: this supports Android assistant keys, but the tested Gemini's silver button is a call key and does not currently start Memo. Choosing Pocket Office replaces the current assistant and registers Memo for hands-free voice search. Disable the side button in the Memo menu to undo the registration. Microphone access is required.", "Experimenteel: dit ondersteunt Android-assistenttoetsen, maar de zilveren knop van de geteste Gemini is een beltoets en start Memo nog niet. Pocket Office kiezen vervangt de huidige assistent en meldt Memo aan voor handsfree spraakzoeken. Schakel de zijknop uit in het Memo-menu om die aanmelding ongedaan te maken. Microfoontoegang is nodig.") }
   .negativeUi("Annuleren", null).positiveUi("Doorgaan") { _, _ -> context.startActivity(Intent(context, MemoPermissionActivity::class.java).putExtra("side-setup", true)) }.showUi()
 }
 fun railCommands() = listOf(record, play, delete, setup)
 override fun menuOrder()=AppMenus.order("Memo")
 override fun menuCommands() = railCommands() + disableSide
 override fun statusText(): CharSequence = heading.text
}
