import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.Connection
import java.sql.DriverManager
import kotlin.uuid.Uuid

/**
 * One throwaway PostgreSQL in Docker for the whole test run (started on first use,
 * removed by Testcontainers when the JVM exits). Every test gets its OWN empty database
 * inside it, so tests can't see each other's rows and order doesn't matter.
 */
object TestPostgres {
	val container: PostgreSQLContainer by lazy {
		PostgreSQLContainer("postgres:18-alpine").apply { start() }
	}
}

/** Connection details for one fresh, empty database. Nothing is migrated yet. */
data class TestDatabase(val url: String, val user: String, val password: String) {
	fun connect(): Connection = DriverManager.getConnection(url, user, password)
	override fun toString() = "TestDatabase(url=$url)"
}

fun freshDatabase(): TestDatabase {
	val pg = TestPostgres.container
	val name = "veil_test_" + Uuid.random().toHexString()
	DriverManager.getConnection(pg.jdbcUrl, pg.username, pg.password).use { admin ->
		admin.createStatement().use { it.execute("CREATE DATABASE $name") }
	}
	val url = "jdbc:postgresql://${pg.host}:${pg.getMappedPort(5432)}/$name"
	return TestDatabase(url, pg.username, pg.password)
}
