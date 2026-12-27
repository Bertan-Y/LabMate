package com.labmate.app.editor.calc

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.appcompat.widget.Toolbar
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import com.labmate.app.R
import com.labmate.app.editor.calc.model.CellStyle

class FormatCellsDialogFragment : DialogFragment() {

    private lateinit var tabLayout: TabLayout
    private lateinit var viewPager: ViewPager2
    private lateinit var toolbar: Toolbar
    private lateinit var btnCancel: Button
    private lateinit var btnOk: Button

    var initialStyle: CellStyle = CellStyle()
    var onStyleConfirmed: ((CellStyle) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.Theme_LabMate)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.dialog_format_cells, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        tabLayout = view.findViewById(R.id.tabLayout)
        viewPager = view.findViewById(R.id.viewPager)
        toolbar = view.findViewById(R.id.toolbar)
        btnCancel = view.findViewById(R.id.btnCancel)
        btnOk = view.findViewById(R.id.btnOk)

        toolbar.setNavigationOnClickListener { dismiss() }
        btnCancel.setOnClickListener { dismiss() }
        btnOk.setOnClickListener {
            // Collect data from fragments and confirm
            // For now, just dismiss
            onStyleConfirmed?.invoke(initialStyle) // Mock update
            dismiss()
        }

        setupViewPager()
    }

    private fun setupViewPager() {
        val adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = 6
            override fun createFragment(position: Int): Fragment {
                return when (position) {
                    0 -> NumberFormatFragment()
                    1 -> AlignmentFormatFragment()
                    2 -> FontFormatFragment()
                    3 -> BorderFormatFragment()
                    4 -> FillFormatFragment()
                    else -> ProtectionFormatFragment()
                }
            }
        }
        viewPager.adapter = adapter

        val titles = listOf("Sayılar", "Hizalama", "Yazı Tipi", "Kenarlıklar", "Zemin", "Koruma")
        TabLayoutMediator(tabLayout, viewPager) { tab, position ->
            tab.text = titles[position]
        }.attach()
    }
    
    // Stub fragment classes for now
    class NumberFormatFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return inflater.inflate(R.layout.tab_format_number, container, false)
        }
    }
    
    class AlignmentFormatFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return inflater.inflate(R.layout.tab_format_alignment, container, false)
        }
    }

    class FontFormatFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return View(context) // TODO: Implement font tab
        }
    }

    class BorderFormatFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return View(context) // TODO: Implement border tab
        }
    }

    class FillFormatFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return View(context) // TODO: Implement fill tab
        }
    }

    class ProtectionFormatFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
            return View(context) // TODO: Implement protection tab
        }
    }
}
