package com.todomanager.todo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.todomanager.todo.ui.TodoApp
import com.todomanager.todo.ui.TodoViewModel
import com.todomanager.todo.ui.theme.TodoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TodoViewModel by viewModels {
        TodoViewModel.Factory((application as TodoApplication).repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TodoTheme {
                TodoApp(viewModel)
            }
        }
    }
}
