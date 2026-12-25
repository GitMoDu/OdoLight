package com.dogecoding.odolight

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.dogecoding.odolight.cloud.OdoLightCloudViewModel
import com.dogecoding.odolight.databinding.ActivityMainBinding
import com.dogecoding.odolight.ui.LampsViewModel

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    // Shared activity-scoped ViewModels consumed by all Fragments in the NavGraph.
    @Suppress("unused")
    private val lampsViewModel: LampsViewModel by viewModels()
    private val cloudViewModel: OdoLightCloudViewModel by viewModels()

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
