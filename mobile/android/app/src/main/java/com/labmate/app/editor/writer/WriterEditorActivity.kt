package com.labmate.app.editor.writer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.labmate.app.R
import com.labmate.app.databinding.ActivityWriterEditorBinding
import com.labmate.app.editor.writer.viewmodel.WriterViewModel
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.labmate.app.databinding.DialogInsertTableBinding
import com.labmate.app.databinding.DialogInsertShapeBinding
import com.labmate.app.databinding.DialogFontSettingsBinding
import com.labmate.app.editor.writer.model.ShapeType
import com.labmate.app.editor.writer.model.ChartType

class WriterEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWriterEditorBinding
    private val viewModel: WriterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWriterEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupListeners()
        observeViewModel()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.topToolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)
        binding.topToolbar.setNavigationOnClickListener { finish() }
        binding.topToolbar.inflateMenu(R.menu.writer_menu)
    }

    private fun setupListeners() {
        binding.btnBold.setOnClickListener {
            viewModel.toggleBold()
        }

        binding.btnFont.setOnClickListener {
            showFontSettingsDialog()
        }

        binding.btnStyle.setOnClickListener {
            binding.drawerLayout.openDrawer(androidx.core.view.GravityCompat.END)
        }

        binding.btnTable.setOnClickListener {
            showInsertTableDialog()
        }

        binding.btnImg.setOnClickListener {
            // In a real app, launch image picker. Here we mock it.
            viewModel.insertImage(null)
        }

        binding.btnChart.setOnClickListener {
            viewModel.insertChart(ChartType.COLUMN)
        }
        
        binding.topToolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_insert_shape -> {
                    showInsertShapeDialog()
                    true
                }
                R.id.action_insert_chart -> {
                    viewModel.insertChart(ChartType.COLUMN)
                    true
                }
                R.id.action_find_replace -> {
                    binding.layoutFindReplace.cardFindReplace.visibility = android.view.View.VISIBLE
                    true
                }
                else -> false
            }
        }

        binding.layoutFindReplace.btnCloseFind.setOnClickListener {
            binding.layoutFindReplace.cardFindReplace.visibility = android.view.View.GONE
        }

        binding.layoutFindReplace.btnNext.setOnClickListener {
            val query = binding.layoutFindReplace.etFind.text.toString()
            viewModel.findText(query, binding.layoutFindReplace.cbCaseSensitive.isChecked, binding.layoutFindReplace.cbRegex.isChecked)
        }

        binding.layoutFindReplace.btnReplaceAll.setOnClickListener {
            val query = binding.layoutFindReplace.etFind.text.toString()
            val replacement = binding.layoutFindReplace.etReplace.text.toString()
            viewModel.replaceAll(query, replacement, binding.layoutFindReplace.cbCaseSensitive.isChecked, binding.layoutFindReplace.cbRegex.isChecked)
        }
        
        // Mocking typing for now
        binding.pageCanvas.setOnClickListener {
            viewModel.insertText(" ")
        }
    }

    private fun observeViewModel() {
        viewModel.document.observe(this) { doc ->
            binding.pageCanvas.setDocument(doc)
            binding.etFileName.setText(doc.name)
        }
        viewModel.searchResults.observe(this) { results ->
            binding.pageCanvas.setSearchResults(results)
            binding.layoutFindReplace.tvMatchCount.text = "${results.size} eşleşme"
        }
    }

    private fun showInsertTableDialog() {
        val dialog = BottomSheetDialog(this)
        val dialogBinding = DialogInsertTableBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        dialogBinding.gridSelector.onGridSizeChanged = { cols: Int, rows: Int ->
            dialogBinding.tvGridSize.text = "$cols sütun × $rows satır"
        }

        dialogBinding.btnInsert.setOnClickListener {
            val (cols, rows) = dialogBinding.gridSelector.getSelectedSize()
            val hasHeader = dialogBinding.switchHeader.isChecked
            viewModel.insertTable(cols, rows, hasHeader)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showInsertShapeDialog() {
        val dialog = BottomSheetDialog(this)
        val dialogBinding = DialogInsertShapeBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        dialogBinding.shapeRect.setOnClickListener {
            viewModel.insertShape(ShapeType.RECTANGLE)
            dialog.dismiss()
        }
        dialogBinding.shapeCircle.setOnClickListener {
            viewModel.insertShape(ShapeType.CIRCLE)
            dialog.dismiss()
        }
        dialogBinding.shapeArrow.setOnClickListener {
            viewModel.insertShape(ShapeType.ARROW_RIGHT)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showFontSettingsDialog() {
        val dialog = BottomSheetDialog(this)
        val dialogBinding = DialogFontSettingsBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)
        
        // Setup ViewPager/Tabs here
        
        dialogBinding.btnApplyFont.setOnClickListener {
            // Apply font settings logic
            dialog.dismiss()
        }

        dialog.show()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        // Inflate menu here if needed
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    companion object {
        fun openNew(context: Context) {
            val intent = Intent(context, WriterEditorActivity::class.java)
            context.startActivity(intent)
        }

        fun openFile(context: Context, fileUri: Uri) {
            val intent = Intent(context, WriterEditorActivity::class.java).apply {
                data = fileUri
            }
            context.startActivity(intent)
        }
    }
}
