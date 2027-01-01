package com.spiritfenix.veil.client

import com.spiritfenix.veil.client.auth.AuthViewModel
import com.spiritfenix.veil.client.chat.ChatsViewModel
import com.spiritfenix.veil.client.conversation.ConversationViewModel
import com.spiritfenix.veil.client.unlock.UnlockViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val clientModule = module {
	viewModel { UnlockViewModel(get()) }
	viewModel { params -> AuthViewModel(params.get()) }
	viewModel { params -> ChatsViewModel(params.get()) }
	viewModel { params -> ConversationViewModel(params.get(), params.get()) }
}