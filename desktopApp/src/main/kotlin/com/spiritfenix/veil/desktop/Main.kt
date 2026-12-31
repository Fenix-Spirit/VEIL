package com.spiritfenix.veil.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.spiritfenix.veil.client.clientModule
import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.FileBlobStorage
import com.spiritfenix.veil.ui.App
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import org.koin.core.context.startKoin
import org.koin.dsl.module
import kotlin.io.path.Path

fun main() {
	val dir = System.getenv("VEIL_DATA_DIR")?.let { Path(it) }
		?: Path(System.getProperty("user.home"), ".veil")
	startKoin {
		modules(
			clientModule, module {
                single<BlobStorage> { FileBlobStorage(dir) }
				single<HttpClientEngine> { CIO.create() }
            }
		)
	}
	application {
		Window(title = "VEIL", onCloseRequest = ::exitApplication) {
			App(serverUrl = System.getenv("VEIL_SERVER") ?: "http://localhost:8080")
		}
	}
}