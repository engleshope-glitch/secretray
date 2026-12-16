package com.daedong.dispatchsms

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.daedong.dispatchsms.data.DispatchStore
import com.daedong.dispatchsms.ui.DispatchApp
import com.daedong.dispatchsms.ui.DispatchViewModel
import com.daedong.dispatchsms.ui.theme.DispatchTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DispatchViewModel by viewModels {
        DispatchViewModel.factory(DispatchStore(applicationContext))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DispatchTheme {
                DispatchApp(viewModel)
            }
        }
    }
}
