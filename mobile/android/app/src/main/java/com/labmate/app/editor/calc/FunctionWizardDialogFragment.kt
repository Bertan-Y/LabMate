package com.labmate.app.editor.calc

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.DialogFragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.labmate.app.R
import com.labmate.app.editor.calc.logic.FunctionInfo
import com.labmate.app.editor.calc.logic.FunctionLibrary

class FunctionWizardDialogFragment : DialogFragment() {

    private lateinit var rvCategories: RecyclerView
    private lateinit var rvFunctions: RecyclerView
    private lateinit var etSearch: EditText
    private lateinit var layoutDetails: LinearLayout
    private lateinit var layoutArgs: LinearLayout
    private lateinit var tvFuncName: TextView
    private lateinit var tvFuncSyntax: TextView
    private lateinit var tvFuncDescription: TextView
    private lateinit var tvResultPreview: TextView
    private lateinit var btnCancel: Button
    private lateinit var btnConfirm: Button
    
    var onFunctionConfirmed: ((String) -> Unit)? = null

    private var selectedFunction: FunctionInfo? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.dialog_function_wizard, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        rvCategories = view.findViewById(R.id.rvCategories)
        rvFunctions = view.findViewById(R.id.rvFunctions)
        etSearch = view.findViewById(R.id.etSearch)
        layoutDetails = view.findViewById(R.id.layoutDetails)
        layoutArgs = view.findViewById(R.id.layoutArgs)
        tvFuncName = view.findViewById(R.id.tvFuncName)
        tvFuncSyntax = view.findViewById(R.id.tvFuncSyntax)
        tvFuncDescription = view.findViewById(R.id.tvFuncDescription)
        tvResultPreview = view.findViewById(R.id.tvResultPreview)
        btnCancel = view.findViewById(R.id.btnCancel)
        btnConfirm = view.findViewById(R.id.btnConfirm)

        setupLists()
        setupSearch()
        
        btnCancel.setOnClickListener { dismiss() }
        btnConfirm.setOnClickListener {
            selectedFunction?.let { func ->
                val formula = buildFormula(func)
                onFunctionConfirmed?.invoke(formula)
                dismiss()
            }
        }
    }

    private fun setupLists() {
        rvCategories.layoutManager = LinearLayoutManager(context)
        rvCategories.adapter = CategoryAdapter(FunctionLibrary.categories) { category ->
            filterFunctions(category, etSearch.text.toString())
        }

        rvFunctions.layoutManager = LinearLayoutManager(context)
        rvFunctions.adapter = FunctionAdapter(FunctionLibrary.functions) { func ->
            showDetails(func)
        }
    }

    private fun setupSearch() {
        etSearch.addTextChangedListener {
            filterFunctions(null, it.toString())
        }
    }

    private fun filterFunctions(category: String?, query: String) {
        val filtered = FunctionLibrary.functions.filter {
            (category == null || category == "Tümü" || it.category == category) &&
            it.name.contains(query, ignoreCase = true)
        }
        (rvFunctions.adapter as FunctionAdapter).updateList(filtered)
    }

    private fun showDetails(func: FunctionInfo) {
        selectedFunction = func
        layoutDetails.visibility = View.VISIBLE
        tvFuncName.text = func.name
        tvFuncSyntax.text = func.syntax
        tvFuncDescription.text = func.description
        
        layoutArgs.removeAllViews()
        func.args.forEach { arg ->
            val argView = LayoutInflater.from(context).inflate(R.layout.item_function_arg, layoutArgs, false)
            argView.findViewById<TextView>(R.id.tvArgName).text = if (arg.optional) "[${arg.name}]" else arg.name
            argView.findViewById<TextView>(R.id.tvArgDescription).text = arg.description
            argView.findViewById<EditText>(R.id.etArgValue).addTextChangedListener { updatePreview() }
            layoutArgs.addView(argView)
        }
        updatePreview()
    }

    private fun updatePreview() {
        selectedFunction?.let { func ->
            tvResultPreview.text = "Sonuç: " + buildFormula(func)
        }
    }

    private fun buildFormula(func: FunctionInfo): String {
        val sb = StringBuilder("=")
        sb.append(func.name).append("(")
        val args = mutableListOf<String>()
        for (i in 0 until layoutArgs.childCount) {
            val argView = layoutArgs.getChildAt(i)
            val et = argView.findViewById<EditText>(R.id.etArgValue)
            val value = et.text.toString()
            if (value.isNotEmpty()) args.add(value)
        }
        sb.append(args.joinToString("; "))
        sb.append(")")
        return sb.toString()
    }

    inner class CategoryAdapter(private val items: List<String>, private val onClick: (String) -> Unit) : RecyclerView.Adapter<CategoryAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(LayoutInflater.from(parent.context).inflate(android.R.layout.simple_list_item_1, parent, false))
        override fun onBindViewHolder(holder: VH, position: Int) {
            (holder.itemView as TextView).text = items[position]
            holder.itemView.setOnClickListener { onClick(items[position]) }
        }
        override fun getItemCount() = items.size
    }

    inner class FunctionAdapter(private var items: List<FunctionInfo>, private val onClick: (FunctionInfo) -> Unit) : RecyclerView.Adapter<FunctionAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(LayoutInflater.from(parent.context).inflate(android.R.layout.simple_list_item_2, parent, false))
        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.itemView.findViewById<TextView>(android.R.id.text1).text = items[position].name
            holder.itemView.findViewById<TextView>(android.R.id.text2).text = items[position].description
            holder.itemView.setOnClickListener { onClick(items[position]) }
        }
        override fun getItemCount() = items.size
        fun updateList(newList: List<FunctionInfo>) {
            items = newList
            notifyDataSetChanged()
        }
    }
}
