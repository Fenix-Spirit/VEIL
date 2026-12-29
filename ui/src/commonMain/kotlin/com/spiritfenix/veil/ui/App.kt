package com.spiritfenix.veil.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.spiritfenix.veil.ui.theme.VeilTheme

@Composable
fun App() {
	VeilTheme {
		Surface(Modifier.fillMaxSize()) {
			Text("VEIL")
		}
	}
}