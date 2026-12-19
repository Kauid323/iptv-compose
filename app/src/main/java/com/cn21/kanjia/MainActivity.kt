package com.cn21.kanjia

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cn21.kanjia.ui.AppViewModel
import com.cn21.kanjia.ui.LoginScreen
import com.cn21.kanjia.ui.MainScreen
import com.cn21.kanjia.ui.theme.KanJiaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val vm: AppViewModel = viewModel()
            KanJiaTheme {
                AppRoot(vm)
            }
        }
    }
}

@Composable
private fun AppRoot(vm: AppViewModel) {
    if (vm.authenticated) {
        MainScreen(vm)
    } else {
        LoginScreen(vm)
    }
}
