package dev.nazatric.kubedroid.gui

import org.junit.Assert.assertEquals
import org.junit.Test

class GuiPortsParserTest {
    @Test fun parsesOnlyLoopbackListeningPortsThenExcludesDeduplicatesAndSorts() {
        val tcp = """  sl  local_address rem_address   st
   0: 0100007F:1F90 00000000:0000 0A
   1: 00000000:0BB8 00000000:0000 0A
   2: 0100007F:0BB8 00000000:0000 01
   3: 04030201:2328 00000000:0000 0A
"""
        val tcp6 = """  sl  local_address rem_address   st
   0: 00000000000000000000000000000001:1451 00000000000000000000000000000000:0000 0A
"""
        assertEquals(listOf(5201, 8080), GuiPortsParser.parse(tcp, tcp6, excludePort = 3000))
    }
}
