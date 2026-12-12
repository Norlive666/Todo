package cn.norlive.focus

import cn.norlive.focus.data.*
import org.junit.Assert.*
import org.junit.Test

class DistributionTest {
    private val rows = listOf(
        FocusRecord("a","概率论",0,90000,60,listOf(FocusSpan(0,30000),FocusSpan(60000,90000)),"学习"),
        FocusRecord("a","概率论",90000,100000,10,category="学习"),
        FocusRecord("b","英语",100000,120000,20,category="学习",stopwatch=true)
    )
    @Test fun periodBoundaryAndPauses() {
        assertEquals(listOf("概率论" to 30),distribution(rows,0,60000,true))
        assertTrue(distribution(rows,30000,60000,false).isEmpty())
        assertEquals(listOf("概率论" to 40,"英语" to 20),distribution(rows,60000,120000,true))
    }
    @Test fun switchBetweenTaskAndCategory() {
        assertEquals(listOf("学习" to 90),distribution(rows,0,120000,false))
        assertEquals(listOf("概率论" to 70,"英语" to 20),distribution(rows,0,120000,true))
    }
}
