package dev.tester

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.widget.*

/** Android's own widgets with no look of their own, to see what the overlay makes of them. `-e show dialog|list|menu|toast|snack|date|time|progress`. */
class Plain : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); title = "Plain"
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 8) }
        val button = Button(this).apply { text = "Button" }
        fun add(v: android.view.View) = box.addView(v, LinearLayout.LayoutParams(-1, -2))
        add(Switch(this).apply { text = "On"; isChecked = true }); add(Switch(this).apply { text = "Off" })
        add(SeekBar(this).apply { max = 100; progress = 40 }); add(EditText(this).apply { setText("Some text") })
        add(CheckBox(this).apply { text = "Check box"; isChecked = true }); add(RadioButton(this).apply { text = "Radio button"; isChecked = true })
        add(Spinner(this).apply { adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, listOf("First choice", "Second", "Third")) })
        add(button); add(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { progress = 60 })
        setContentView(ScrollView(this).apply { addView(box); fitsSystemWindows = true })
        window.decorView.postDelayed({ when (intent.getStringExtra("show")) {
            "dialog" -> AlertDialog.Builder(this).setTitle("Delete Message").setMessage("Are you sure you want to delete this message?").setPositiveButton("Delete", null).setNegativeButton("Cancel", null).show()
            "list" -> AlertDialog.Builder(this).setTitle("Ringtone").setSingleChoiceItems(arrayOf("Antler", "Spirit", "Paint Drop", "None"), 1, null).setNegativeButton("Cancel", null).show()
            "menu" -> PopupMenu(this, button).apply { listOf("Copy", "Forward", "Delete").forEach { menu.add(it) }; show() }
            "toast" -> Toast.makeText(this, "Message deleted", Toast.LENGTH_LONG).show()
            "share" -> startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "Harbour walk at nine"), null))
            "date" -> DatePickerDialog(this, null, 2026, 11, 31).show()
            "time" -> TimePickerDialog(this, null, 7, 30, false).show()
        } }, 500)
    }
}
