package com.mw.churchattendance.ui.attendance

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.databinding.DataBindingUtil
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayoutMediator
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseTabFragment
import com.mw.churchattendance.databinding.FragmentTabAttendanceBinding
import com.mw.churchattendance.util.adapters.ViewPager2Adapter
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class AttendanceFragment : BaseTabFragment() {

    lateinit var binding: FragmentTabAttendanceBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_tab_attendance, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tabLayout = binding.tbLayout
        viewPager2 = binding.vwPager

        setupTabBinding()
        handleDeepLinkTabSwitch() // Safe now — viewPager2 is initialized

        viewPager2.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                // analytics or logic
            }
        })
    }

    override fun setupTabBinding() {
        viewPager2Adapter = ViewPager2Adapter(requireActivity())
        viewPager2Adapter.addFragment(AttendanceTodayFragment())
        viewPager2Adapter.addFragment(AttendancePastFragment())

        viewPager2.adapter = viewPager2Adapter

        TabLayoutMediator(tabLayout, viewPager2) { tab, position ->
            tab.text = when (position) {
                0 -> "Today"
                1 -> "History"
                else -> "Tab ${position + 1}"
            }
        }.attach()
    }
}
