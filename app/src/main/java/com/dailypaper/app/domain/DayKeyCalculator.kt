package com.dailypaper.app.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object DayKeyCalculator {

    /**
     * A "day" runs from [deliveryTime] on one calendar date to [deliveryTime] on the next.
     * If current local time is before [deliveryTime], we are still in yesterday's delivery window.
     */
    fun currentDayKey(
        clock: Clock,
        deliveryTime: LocalTime,
        debugDayOffset: Int = 0
    ): LocalDate {
        val now = ZonedDateTime.now(clock)
        val baseDate = if (now.toLocalTime().isBefore(deliveryTime)) {
            now.toLocalDate().minusDays(1)
        } else {
            now.toLocalDate()
        }
        return baseDate.plusDays(debugDayOffset.toLong())
    }

    /**
     * Computes the next [Instant] at which [deliveryTime] will occur in [clock]'s time zone.
     */
    fun nextDeliveryTriggerInstant(
        clock: Clock,
        deliveryTime: LocalTime
    ): Instant {
        val now = ZonedDateTime.now(clock)
        val todayAtDelivery = now.toLocalDate().atTime(deliveryTime).atZone(clock.zone)
        val next = if (todayAtDelivery.toInstant().isAfter(clock.instant())) {
            todayAtDelivery
        } else {
            now.toLocalDate().plusDays(1).atTime(deliveryTime).atZone(clock.zone)
        }
        return next.toInstant()
    }
}
