package com.dogecoding.homelight

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.dogecoding.homelight.cloud.HomeLightCloudViewModel
import com.dogecoding.homelight.databinding.ActivityMainBinding
import com.dogecoding.homelight.ui.LampsViewModel

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    // Shared activity-scoped ViewModels consumed by all Fragments in the NavGraph.
    @Suppress("unused")
    private val lampsViewModel: LampsViewModel by viewModels()
    private val cloudViewModel: HomeLightCloudViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainRoot) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom,
            )
            insets
        }

        // Instantiate shared ViewModels so cloud session auto-login starts immediately.
        lampsViewModel
        cloudViewModel
    }
}
