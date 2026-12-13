import com.spiritfenix.veil.server.auth.Argon2PasswordHasher

val testHasher = Argon2PasswordHasher(memoryKiB = 64, iterations = 1, parallelism = 1)