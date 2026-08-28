package com.mw.churchattendance.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.auth.SignInResult
import com.mw.churchattendance.databinding.FragmentLoginBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Gate in front of the desk. Nothing about a child is visible until a rostered staff account
 * is signed in — the Firestore rules enforce the same thing server-side.
 */
@AndroidEntryPoint
class LoginFragment : BaseFragment() {

    private lateinit var binding: FragmentLoginBinding
    private val viewModel: LoginViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_login, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnSignIn.setOnClickListener { attemptSignIn() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.busy.collect { busy ->
                    binding.progress.visibility = if (busy) View.VISIBLE else View.GONE
                    binding.btnSignIn.isEnabled = !busy
                }
            }
        }
    }

    private fun attemptSignIn() {
        binding.tvError.visibility = View.GONE
        viewModel.signIn(
            binding.etEmail.text.toString(),
            binding.etPassword.text.toString()
        ) { result ->
            if (!isAdded) return@signIn
            when (result) {
                is SignInResult.Success -> findNavController().navigate(
                    R.id.action_loginFragment_to_homeFragment
                )

                is SignInResult.Failure -> {
                    binding.tvError.text = result.message
                    binding.tvError.visibility = View.VISIBLE
                }
            }
        }
    }
}
