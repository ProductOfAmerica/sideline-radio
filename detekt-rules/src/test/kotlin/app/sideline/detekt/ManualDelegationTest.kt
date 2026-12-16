package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class ManualDelegationTest(private val env: KotlinEnvironmentContainer) {
    private val storage = """
        interface Storage {
            fun read(key: String): String
            fun write(key: String, value: String)
            fun delete(key: String)
        }
    """.trimIndent()

    @Test
    fun `reports a class where most functions only forward to one property of the interface it implements`() {
        val code = """
            $storage

            class CachedStorage(private val inner: Storage) : Storage {
                private val cache = HashMap<String, String>()

                override fun read(key: String): String = cache.getOrPut(key) { inner.read(key) }

                override fun write(key: String, value: String) = inner.write(key, value)

                override fun delete(key: String) {
                    inner.delete(key)
                }
            }

            class LoggedStorage : Storage {
                private val inner: Storage = CachedStorage(TODO())

                override fun read(key: String): String {
                    return this.inner.read(key)
                }

                override fun write(key: String, value: String) = inner.write(key, value)

                override fun delete(key: String) = inner.delete(key)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(7, 19)
    }

    @Test
    fun `says how many functions forward, to what, and which interface to delegate`() {
        val code = """
            $storage

            class LoggedStorage(private val inner: Storage) : Storage {
                override fun read(key: String): String = inner.read(key)

                override fun write(key: String, value: String) = inner.write(key, value)

                override fun delete(key: String) = println(key)
            }
        """.trimIndent()
        val messages = ManualDelegation(Config.empty).lintWithContext(env, code).map { finding -> finding.message }

        assertThat(messages).containsExactly(
            "2 of the 3 functions of 'LoggedStorage' only forward to 'inner'. " +
                "Delegate Storage to it, as in ': Storage by inner', and keep only the functions that do more.",
        )
    }

    @Test
    fun `accepts calls that change something, half that forward, adapters, functions that override nothing, and delegation with by`() {
        val code = """
            $storage

            class TrimmedStorage(private val inner: Storage?) : Storage {
                override fun read(key: String): String = inner!!.read(key.trim())

                override fun write(key: String, value: String) = inner!!.write(value, key)

                override fun delete(key: String) {
                    inner?.delete(key)
                }
            }

            class HalfStorage(private val inner: Storage) : Storage {
                override fun read(key: String): String = inner.read(key)

                override fun write(key: String, value: String) = inner.write(key, value)

                override fun delete(key: String) = println(key)

                fun clear() = println("cleared")
            }

            class Socket {
                fun read(key: String): String = key
                fun write(key: String, value: String) = println(key + value)
                fun close(code: Int) = println(code)
            }

            class SocketStorage(private val socket: Socket) : Storage {
                override fun read(key: String): String = socket.read(key)

                override fun write(key: String, value: String) = socket.write(key, value)

                override fun delete(key: String) = socket.close(0)
            }

            class Facade(private val inner: Storage) {
                fun read(key: String): String = inner.read(key)

                fun write(key: String, value: String) = inner.write(key, value)
            }

            class DelegatedStorage(private val inner: Storage) : Storage by inner {
                override fun delete(key: String) = println(key)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the fewest forwarding functions in the configuration`() {
        val code = """
            $storage

            class LoggedStorage(private val inner: Storage) : Storage {
                override fun read(key: String): String = inner.read(key)

                override fun write(key: String, value: String) = inner.write(key, value)

                override fun delete(key: String) = println(key)
            }
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("minForwarding" to 3))).isEmpty()
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = ManualDelegation(config).lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
