package com.mw.churchattendance.ui.main

import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.fragment.NavHostFragment
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseActivity
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.databinding.ActivityMainBinding
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding

    @Inject
    lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WindowCompat.setDecorFitsSystemWindows(window, true)

        // Dark status bar icons, because every screen in this app sits on the light
        // color_background and the clock and signal bars have to stay readable on it.
        //
        // This used to set statusBarColor to the pink primary and ask for light (white) icons to
        // sit on it. From Android 15 statusBarColor is ignored outright, so the pink was never
        // painted — the bar fell back to the light background with white icons on it, and the
        // clock, wifi and battery became invisible. Colour the icons for the background that is
        // actually there rather than for one the system no longer lets us paint.
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = true

        skipLoginIfNotNeeded(savedInstanceState)
    }

    /**
     * The graph starts at the login screen so an unauthenticated launch can never show a child's
     * name. Two cases walk straight past it: a build with no Firebase config at all (the app is
     * still fully local), and a session that is already signed in.
     */
    private fun skipLoginIfNotNeeded(savedInstanceState: Bundle?) {
        if (savedInstanceState != null) return

        val alreadyIn = !authRepository.isConfigured || authRepository.isSignedIn
        if (!alreadyIn) return

        val navController = (supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment).navController
        navController.navigate(R.id.action_loginFragment_to_homeFragment)
    }
}
