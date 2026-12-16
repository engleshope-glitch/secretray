package com.memomanager.memo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.memomanager.memo.ui.MemoApp
import com.memomanager.memo.ui.MemoViewModel
import com.memomanager.memo.ui.theme.MemoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MemoViewModel by viewModels {
        MemoViewModel.Factory((application as MemoApplication).repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MemoTheme {
                MemoApp(viewModel)
            }
        }
    }
}
