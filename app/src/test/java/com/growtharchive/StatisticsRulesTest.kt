package com.growtharchive
import com.growtharchive.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
class StatisticsRulesTest {
 @Test fun uniqueContributionAcrossHierarchy(){val date=LocalDate.of(2028,2,29);val f=EffortFact("e","r","child",date,7200);val a=ActivityAnalysis(listOf(CategoryNode("parent",null,"学习"),CategoryNode("child","parent","Java")),listOf(ActivityRecord("r","child",date)),listOf(f,f),setOf("parent","child"));assertEquals(7200L,a.overview().seconds);assertEquals(7200L,a.overview().amounts.sumOf{it.seconds});assertEquals(7200L,a.trend(trendRanges(DateRange.month(date),emptyList())).sumOf{it.values.sum()})}
 @Test fun journalDateRanges(){assertEquals(LocalDate.of(2028,3,1),journalRange("月记",LocalDate.of(2028,2,29)).endExclusive);assertEquals(LocalDate.of(2026,12,28),journalRange("周记",LocalDate.of(2027,1,1)).start)}
 @Test fun noTextDrag(){assertEquals(listOf("t1","t2","i"),moveNonText(listOf("t1","i","t2"),1,2){it.startsWith("t")});assertEquals(listOf("t1","i","t2"),moveNonText(listOf("t1","i","t2"),0,2){it.startsWith("t")})}
}
