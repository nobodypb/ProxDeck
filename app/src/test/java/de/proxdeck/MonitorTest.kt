package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MonitorTest {
    @Test fun nodeAndGuestSeries() {
        assertEquals(75.0,sample(JSONObject("""{"memused":3,"memtotal":4}"""),"ram"))
        assertEquals(25.0,sample(JSONObject("""{"mem":1,"maxmem":4}"""),"ram"))
        assertEquals(1.5,sample(JSONObject("""{"cpu":0.015}"""),"cpu"))
        assertEquals(0.0,sample(JSONObject("""{"iowait":0}"""),"iowait"))
    }
    @Test fun missingDataIsNotZero() {
        for(json in listOf("{}","""{"mem":1,"maxmem":0}""","""{"mem":null,"maxmem":5}"""))
            assertNull(sample(JSONObject(json),"ram"))
        assertNull(sample(JSONObject(),"cpu"))
        assertTrue(sizeText(1048576.0).endsWith(" MiB"))
    }
}
