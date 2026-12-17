package com.growtharchive
import org.junit.Test
import org.junit.Assert.*
import com.growtharchive.domain.*
import java.time.*
class RulesTest {
 @Test fun naturalPeriods(){assertEquals(LocalDate.of(2026,12,28),DateRange.week(LocalDate.of(2027,1,1)).start);assertEquals(29,calendarCells(YearMonth.of(2028,2)).filterNotNull().size);assertEquals(LocalDate.of(2028,3,1),DateRange.month(LocalDate.of(2028,2,29)).endExclusive)}
 @Test fun categoryTree(){val t=CategoryTree(listOf(CategoryNode("a",null,"学习"),CategoryNode("b","a","Java")));assertEquals(setOf("a","b"),t.descendants(setOf("a","b")));assertTrue(runCatching{CategoryTree(listOf(CategoryNode("a","b","A"),CategoryNode("b","a","B")))}.isFailure)}
 @Test fun effortIdentity(){val d=LocalDate.of(2026,12,31);val a=EffortFact("1","r","a",d,7200);val b=EffortFact("2","r","b",d.plusDays(1),1800);assertEquals(9000L,totalSeconds(listOf(a,a,b),setOf("r")));assertEquals(1800L,totalSeconds(listOf(a,b),setOf("r"),range=DateRange.day(d.plusDays(1))));assertEquals(0L,totalSeconds(listOf(a,b),emptySet()))}
 @Test fun exactDuration(){assertEquals(9000L,parseSeconds("2.5"));assertEquals(1L,parseSeconds("0.0002777778"));assertTrue(runCatching{parseSeconds("-1")}.isFailure)}
 @Test fun hourMinuteAndNonZeroHelpers(){
  assertEquals(1 to 30, splitHoursMinutes("1.5"))
  assertEquals(0 to 15, splitHoursMinutes("0.25"))
  assertEquals("1.5", hoursFromHm(1, 30))
  val allZero = listOf("a" to 0L, "b" to 0L)
  assertEquals(allZero, nonZeroOrAll(allZero) { it.second })
  val mixed = listOf("a" to 0L, "b" to 1800L, "c" to 0L)
  assertEquals(listOf("b" to 1800L), nonZeroOrAll(mixed) { it.second })
 }
}
