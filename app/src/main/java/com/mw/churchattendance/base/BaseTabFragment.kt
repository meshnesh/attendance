package com.mw.churchattendance.base

import android.os.Bundle
import android.view.View
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import com.mw.churchattendance.util.adapters.ViewPager2Adapter

/***
 * This fragment has the viewpageradapter class
 * Should be inherited wherever a viewpager is in use
 */
abstract class BaseTabFragment : BaseFragment() {

    lateinit var viewPager2Adapter: ViewPager2Adapter
    lateinit var viewPager2: ViewPager2
    lateinit var tabLayout: TabLayout

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Defer deeplink logic as well if needed
        // OR move to child if it needs ViewPager2 ready
    }

    protected fun handleDeepLinkTabSwitch() {
        arguments?.getString("tab")?.let { tab ->
            val index = when (tab) {
                "1" -> 0
                "2" -> 1
                "3" -> 2
                else -> 0
            }
            viewPager2.setCurrentItem(index, false)
        }
    }

    abstract fun setupTabBinding()
}