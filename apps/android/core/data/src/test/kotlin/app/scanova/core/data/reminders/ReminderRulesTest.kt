package app.scanova.core.data.reminders

import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderRulesTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val due = LocalDate.of(2026, 12, 20)
    private val bill = Reminder(due, ReminderKind.DUE, daysBefore = 3)

    private fun at(time: String): ZonedDateTime = LocalDateTime.parse(time).atZone(zone)

    private fun plan(now: String, vararg reminders: StoredReminder, canNotify: Boolean = true): ReminderPlan =
        ReminderRules.plan(reminders.toList(), at(now), canNotify)

    private fun stored(reminder: Reminder = bill, toldOn: String? = null, id: String = "a"): StoredReminder =
        StoredReminder(id, reminder, toldOn?.let(LocalDate::parse))

    @Test
    fun `it speaks up some days before and again on the day`() {
        assertEquals(ReminderPlan(emptyList(), at("2026-12-17T09:00")), plan("2026-12-10T12:00", stored()))
        assertEquals(ReminderPlan(listOf("a"), at("2026-12-20T09:00")), plan("2026-12-17T09:00", stored()))
        assertEquals(ReminderPlan(emptyList(), at("2026-12-20T09:00")), plan("2026-12-18T09:00", stored(toldOn = "2026-12-17")))
        assertEquals(ReminderPlan(listOf("a"), null), plan("2026-12-20T09:00", stored(toldOn = "2026-12-17")))
        assertEquals(ReminderPlan(emptyList(), null), plan("2026-12-20T15:00", stored(toldOn = "2026-12-20")))
    }

    @Test
    fun `a reminder for the day only has one day`() {
        val onTheDay = stored(bill.copy(daysBefore = 0))
        assertEquals(ReminderPlan(emptyList(), at("2026-12-20T09:00")), plan("2026-12-19T12:00", onTheDay))
        assertEquals(ReminderPlan(listOf("a"), null), plan("2026-12-20T10:00", onTheDay))
    }

    @Test
    fun `a phone that was off catches up, but not on old news`() {
        assertEquals(listOf("a"), plan("2026-12-19T11:00", stored()).tell)
        assertEquals(listOf("a"), plan("2026-12-27T11:00", stored()).tell)
        assertEquals(ReminderPlan(emptyList(), null), plan("2026-12-28T11:00", stored()))
    }

    @Test
    fun `it is silent at night and speaks up in the morning`() {
        assertEquals(ReminderPlan(emptyList(), at("2026-12-20T09:00")), plan("2026-12-20T01:30", stored(toldOn = "2026-12-17")))
        assertEquals(ReminderPlan(emptyList(), at("2026-12-19T09:00")), plan("2026-12-18T22:00", stored()))
    }

    @Test
    fun `without permission nothing counts as told and the next day is still planned`() {
        assertEquals(ReminderPlan(emptyList(), at("2026-12-20T09:00")), plan("2026-12-18T12:00", stored(), canNotify = false))
        assertEquals(ReminderPlan(emptyList(), null), plan("2026-12-21T01:00", stored(), canNotify = false))
    }

    @Test
    fun `the earliest day of all documents wakes the phone`() {
        val passport = stored(Reminder(LocalDate.of(2027, 6, 1), ReminderKind.EXPIRY, daysBefore = 30), id = "b")
        val plan = plan("2026-12-17T10:00", passport, stored())
        assertEquals(ReminderPlan(listOf("a"), at("2026-12-20T09:00")), plan)
        assertEquals(at("2027-05-02T09:00"), plan("2026-12-21T10:00", passport, stored(toldOn = "2026-12-20")).wakeAt)
        assertNull(plan("2026-12-21T10:00").wakeAt)
    }

    @Test
    fun `how close a day is`() {
        assertEquals(ReminderState.LATER, bill.stateOn(due.minusDays(4)))
        assertEquals(ReminderState.SOON, bill.stateOn(due.minusDays(3)))
        assertEquals(ReminderState.TODAY, bill.stateOn(due))
        assertEquals(ReminderState.PAST, bill.stateOn(due.plusDays(1)))
        assertEquals(ReminderState.LATER, bill.copy(daysBefore = 0).stateOn(due.minusDays(1)))
    }
}
