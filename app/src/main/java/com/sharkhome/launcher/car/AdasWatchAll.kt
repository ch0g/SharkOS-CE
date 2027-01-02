package com.sharkhome.launcher.car

import java.lang.reflect.Method

/**
 * Optional "watch all ADAS getters" filter. Zero-arg int/boolean reads only; callers skip
 * methods that throw so one bad getter cannot stop the poll.
 */
object AdasWatchAll {
    fun isPollable(method: Method): Boolean {
        if (method.parameterTypes.isNotEmpty()) return false
        if (!method.name.startsWith("get") && !method.name.startsWith("is")) return false
        val t = method.returnType
        return t == Int::class.javaPrimitiveType || t == Integer::class.java ||
            t == Boolean::class.javaPrimitiveType || t == java.lang.Boolean::class.java
    }

    fun label(device: String, method: String): String = "all.$device.$method"
}
