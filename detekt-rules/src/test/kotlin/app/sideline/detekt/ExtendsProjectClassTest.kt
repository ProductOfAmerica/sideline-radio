package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class ExtendsProjectClassTest(private val env: KotlinEnvironmentContainer) {
    @Test
    fun `reports a class or object of the project that extends a class of the project`() {
        val code = """
            package app.sideline.radio

            abstract class Truck

            open class Vehicle(val wheels: Int)

            sealed class State {
                object Idle : State()
            }

            class TrailerTruck : Truck()

            class Car : Vehicle(4), Comparable<Car> {
                override fun compareTo(other: Car) = 0
            }

            val bike = object : Vehicle(2) {}
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(11, 13, 17)
    }

    @Test
    fun `leaves the cases of a sealed class alone unless the configuration turns that off, but not a class below them`() {
        val code = """
            package app.sideline.radio

            sealed class State {
                object Idle : State()

                abstract class Busy : State()
            }

            data class Playing(val station: String) : State()

            class Buffering : State.Busy()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(11)
        assertThat(reportedLines(code, TestConfig("ignoreSealedParents" to false))).containsExactly(4, 6, 9, 11)
    }

    @Test
    fun `accepts interfaces, delegation, enums and library classes`() {
        val code = """
            package app.sideline.radio

            interface Storage

            class Disk : Storage

            class Wrapper(private val storage: Storage) : Storage by storage

            class Failure : Exception("Failed")

            enum class Mode { ON, OFF }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the project packages in the configuration`() {
        val code = """
            package com.example

            abstract class Truck

            class TrailerTruck : Truck()
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
        assertThat(reportedLines(code, TestConfig("projectPackages" to listOf("com.example")))).containsExactly(5)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = ExtendsProjectClass(config).lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
