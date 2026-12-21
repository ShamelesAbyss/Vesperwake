package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.SlotState
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.security.SecureRandom

/** Title-screen choices reuse existing slot semantics; opening a list never starts a Field. */
internal class StartupExpeditions(
    private val activity: Activity,
    private val open: (WorldSlot) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var current: AlertDialog? = null

    private data class Row(val slot: WorldSlot, val state: SlotState?, val seed: Long?) {
        val enabled get() = state == SlotState.READY || state == SlotState.VACANT
        val text: String get() = "${slot.displayName} · " + when (state) {
            SlotState.READY -> "seed $seed"
            SlotState.VACANT -> if (slot == WorldSlot.LEGACY) "start default world" else "empty · create world"
            SlotState.READ_ONLY -> "read-only · kept"
            SlotState.DAMAGED -> "damaged · kept"
            SlotState.INTERRUPTED -> "interrupted · kept"
            null -> "unable to read · kept"
        }
    }

    fun show() {
        if (current != null) return
        val waiting = AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle("Choose expedition")
            .setMessage("Checking local world saves…").setNegativeButton("Cancel", null).create()
        show(waiting)
        val directory = SlotDirectory(activity.filesDir.toPath())
        WorldLane.worker.execute {
            val rows = WorldSlot.entries.map { slot ->
                val existing = runCatching { directory.open(slot) }.getOrNull()
                Row(slot, existing?.state, existing?.seed)
            }
            main.post {
                if (!owns(waiting)) return@post
                val list = object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1,
                    rows.map { it.text }) {
                    override fun getView(position:Int, convertView:android.view.View?, parent:android.view.ViewGroup):android.view.View {
                        val view=super.getView(position,convertView,parent) as android.widget.TextView
                        FieldworkSkin.listRow(view,isEnabled(position))
                        view.setCompoundDrawablesRelative(MenuSeal(1).apply {
                            val side=(24*activity.resources.displayMetrics.density).toInt()
                            setBounds(0,0,side,side)
                        },null,null,null)
                        return view
                    }
                    override fun areAllItemsEnabled() = false
                    override fun isEnabled(position: Int) = rows.getOrNull(position)?.enabled == true
                }
                show(AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle("Choose expedition")
                    .setAdapter(list) { origin, index ->
                        if (current !== origin || !list.isEnabled(index)) return@setAdapter
                        val row = rows[index]
                        if (row.state == SlotState.VACANT && row.slot != WorldSlot.LEGACY)
                            askForSeed(directory, row.slot)
                        else {
                            close()
                            open(row.slot)
                        }
                    }.setNegativeButton("Cancel", null).create())
            }
        }
    }

    fun close() {
        val dialog = current
        current = null
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
    }

    private fun askForSeed(directory: SlotDirectory, slot: WorldSlot) {
        val seed = EditText(activity).apply {
            hint = "World seed"
            contentDescription = "World seed, signed 64-bit integer"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            filters = arrayOf(InputFilter.LengthFilter(20))
        }
        val dialog = AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle("Start ${slot.displayName}")
            .setMessage("Enter a seed or choose a random one. Creating this expedition does not replace any existing world." +
                (HeroWardrobe(activity).chosen?.let { "\nHero · "+it.name } ?: ""))
            .setView(seed).setPositiveButton("Create", null).setNeutralButton("Random seed", null)
            .setNegativeButton("Cancel", null).create()
        show(dialog)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            seed.setText(SecureRandom().nextLong().toString())
            seed.setSelection(seed.length())
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val entered = seed.text.toString()
            if (WorldSlots.parseSeed(entered) == null) seed.error = "Enter a signed 64-bit whole number"
            else if (owns(dialog)) create(directory, slot, entered)
        }
    }

    private fun create(directory: SlotDirectory, slot: WorldSlot, seed: String) {
        val saving = AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle("Creating ${slot.displayName}")
            .setMessage("Verifying a new save in this empty slot…").setCancelable(false).create()
        show(saving)
        WorldLane.worker.execute {
            val made = runCatching { directory.createWithReceipt(slot, seed) }.getOrNull()
            HeroWardrobe(activity).assign(made)
            main.post {
                if (!owns(saving)) return@post
                val success = made?.status == WorldCreationStatus.CREATED
                val result = AlertDialog.Builder(activity,R.style.VesperFieldworkDialog)
                    .setTitle(if (success) "${slot.displayName} is ready" else "Couldn’t create expedition")
                    .setMessage(if (success) "Seed $seed. Other worlds are unchanged."
                        else "The save could not be confirmed. Existing worlds were not replaced.")
                    .setNegativeButton("Close", null)
                if (success) result.setPositiveButton("Enter expedition") { origin, _ ->
                    if (current === origin) {
                        close()
                        open(slot)
                    }
                }
                show(result.create())
            }
        }
    }

    private fun show(dialog: AlertDialog) {
        close()
        if (activity.isDestroyed || activity.isFinishing) return
        current = dialog
        dialog.setOnDismissListener { if (current === dialog) current = null }
        dialog.show()
        FieldworkSkin.decorateShown(dialog, styleList = true)
    }

    private fun owns(dialog: AlertDialog) =
        current === dialog && dialog.isShowing && !activity.isDestroyed && !activity.isFinishing
}
