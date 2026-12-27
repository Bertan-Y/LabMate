package com.labmate.app.editor.calc

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.addTextChangedListener
import com.labmate.app.R
import com.labmate.app.databinding.ActivityCalcEditorBinding
import com.labmate.app.editor.calc.viewmodel.CalcViewModel

class CalcEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCalcEditorBinding
    private val viewModel: CalcViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalcEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupListeners()
        observeViewModel()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.topToolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)
        binding.topToolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupListeners() {
        binding.spreadsheetGrid.onCellSelected = { col, row ->
            viewModel.selectCell(col, row)
        }

        binding.spreadsheetGrid.onCellLongPressed = { col, row ->
            viewModel.selectCell(col, row)
            val dialog = FormatCellsDialogFragment()
            // In a real app, we'd pass the current cell's style
            dialog.onStyleConfirmed = { newStyle ->
                viewModel.updateCellStyle(newStyle)
            }
            dialog.show(supportFragmentManager, "FormatCells")
        }

        binding.etFormula.addTextChangedListener {
            if (binding.etFormula.hasFocus()) {
                viewModel.setCellValue(it.toString())
            }
        }

        binding.btnAddSheet.setOnClickListener {
            viewModel.addSheet()
        }

        binding.btnFx.setOnClickListener {
            val dialog = FunctionWizardDialogFragment()
            dialog.onFunctionConfirmed = { formula ->
                binding.etFormula.setText(formula)
                viewModel.setCellValue(formula)
            }
            dialog.show(supportFragmentManager, "FunctionWizard")
        }

        binding.btnBold.setOnClickListener {
            viewModel.toggleBold()
        }

        binding.btnItalic.setOnClickListener {
            viewModel.toggleItalic()
        }

        binding.btnBgColor.setOnClickListener {
            // Simple color picker mock
            viewModel.setBackgroundColor(android.graphics.Color.YELLOW)
        }
    }

    private fun observeViewModel() {
        viewModel.document.observe(this) { doc ->
            binding.spreadsheetGrid.updateData(doc, viewModel.selection.value!!)
            binding.tvFileName.text = doc.name
            updateSheetTabs(doc)
        }

        viewModel.selection.observe(this) { sel ->
            binding.spreadsheetGrid.updateData(viewModel.document.value!!, sel)
            binding.etNameBox.setText(getCellAddress(sel.startCol, sel.startRow))
        }

        viewModel.formulaBarText.observe(this) { text ->
            if (!binding.etFormula.hasFocus()) {
                binding.etFormula.setText(text)
            }
        }
    }

    private fun updateSheetTabs(doc: com.labmate.app.editor.calc.model.CalcDocument) {
        binding.layoutSheetTabs.removeAllViews()
        doc.sheets.forEachIndexed { index, sheet ->
            val tabView = layoutInflater.inflate(R.layout.item_sheet_tab, binding.layoutSheetTabs, false)
            val tvName = tabView.findViewById<TextView>(R.id.tvSheetName)
            tvName.text = sheet.name
            
            if (index == doc.activeSheetIndex) {
                tabView.setBackgroundResource(R.drawable.bg_sheet_tab_active)
            } else {
                tabView.setBackgroundResource(R.drawable.bg_sheet_tab_inactive)
            }
            
            tabView.setOnClickListener {
                viewModel.setActiveSheet(index)
            }
            binding.layoutSheetTabs.addView(tabView)
        }
    }

    private fun getCellAddress(col: Int, row: Int): String {
        var c = col
        var colName = ""
        while (c >= 0) {
            colName = ('A'.code + (c % 26)).toChar() + colName
            c = (c / 26) - 1
        }
        return "$colName${row + 1}"
    }

    companion object {
        fun openNew(context: android.content.Context) {
            val intent = android.content.Intent(context, CalcEditorActivity::class.java)
            context.startActivity(intent)
        }
    }
}
