package com.spiritfenix.veil.server.db

data class DatabaseConfig(val url: String, val user: String, val password: String) {
	override fun toString(): String {
		return "DatabaseConfig(url='$url', user='$user')"
	}
}