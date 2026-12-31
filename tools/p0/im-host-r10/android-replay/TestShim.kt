package org.junit

// Only the three assertion forms actually used by the two reviewed test classes.
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class Test

object Assert {
    fun assertEquals(expected: Any?, actual: Any?) = check(expected == actual)
    fun assertNotEquals(first: Any?, second: Any?) = check(first != second)
    fun assertTrue(value: Boolean) = check(value)
}
