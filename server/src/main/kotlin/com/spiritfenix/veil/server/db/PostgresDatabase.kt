package com.spiritfenix.veil.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.FlywayException
import org.jetbrains.exposed.v1.jdbc.Database

class PostgresDatabase(config: DatabaseConfig) : AutoCloseable {
	val database: Database
	private val dataSource: HikariDataSource = HikariDataSource(
		HikariConfig().apply {
			jdbcUrl = config.url
			username = config.user
			password = config.password
			maximumPoolSize = 10
		}
	)
	init {
		try {
			Flyway.configure().dataSource(dataSource).load().migrate()
			database = Database.connect(dataSource)
		} catch (e: Throwable) {
			dataSource.close()
			throw e
		}
	}
	override fun close() {
		dataSource.close()
	}
}