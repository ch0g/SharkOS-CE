package com.sharkhome.launcher.system

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.net.URLDecoder

class ProblemReportTest {
    @Test fun `fills in the title and details`() {
        val u = ProblemReport.link("Fan stops & restarts\nEvery time", "SharkOS-CE 1\nModel")
        assertTrue(u.startsWith("https://github.com/xopticghostx/SharkOS-CE/issues/new?title=Fan%20stops%20%26%20restarts&body="))
        assertTrue(URLDecoder.decode(u, "UTF-8").endsWith("SharkOS-CE 1\nModel\n```"))
    }

    @Test fun `stays short enough to scan`() {
        val u = ProblemReport.link("é".repeat(600), (1..60).joinToString("\n") { "line $it of a long crash" })
        assertTrue(u.length <= 1_400, "${u.length}")
    }

    @Test fun `leaves an error's own words out`() {
        val s = ProblemReport.outline(IllegalStateException("home at -33.8, 151.2", RuntimeException("token abc")))
        assertTrue("IllegalStateException" in s && "RuntimeException" in s); assertFalse("151.2" in s || "abc" in s)
    }
}
