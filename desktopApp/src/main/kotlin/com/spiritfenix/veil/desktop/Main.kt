package com.spiritfenix.veil.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.spiritfenix.veil.ui.App

fun main() {
	application {
		Window(title = "VEIL", onCloseRequest = ::exitApplication) {
			App()
		}
	}
}