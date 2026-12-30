package com.spiritfenix.veil.client

import com.spiritfenix.veil.client.unlock.UnlockViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val clientModule = module {
	viewModel { UnlockViewModel(get()) }
}