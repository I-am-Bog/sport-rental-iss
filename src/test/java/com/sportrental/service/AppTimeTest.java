package com.sportrental.service;

import com.sportrental.testsupport.TestClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Проверка общего источника времени: он всегда берет время из часов, которые ему даны. */
class AppTimeTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 10, 30, 45, 123_000_000);

    private final TestClock clock = new TestClock(NOW);
    private final AppTime time = new AppTime(clock);

    /** Текущее время совпадает с часами с точностью до наносекунды. */
    @Test
    @DisplayName("текущее время совпадает с часами с точностью до наносекунды")
    void now() {
        assertEquals(NOW, time.now());
    }

    /** Текущая дата совпадает с датой часов. */
    @Test
    @DisplayName("текущая дата совпадает с датой часов")
    void today() {
        assertEquals(LocalDate.of(2026, 12, 10), time.today());
    }

    /** Для сохранения в аренде секунды отбрасываются. */
    @Test
    @DisplayName("для сохранения в аренде секунды отбрасываются")
    void nowMinute() {
        assertEquals(LocalDateTime.of(2026, 12, 10, 10, 30), time.nowMinute());
    }

    /** Время следует за часами, секунды по-прежнему отбрасываются. */
    @Test
    @DisplayName("время следует за часами, секунды по-прежнему отбрасываются")
    void followsClock() {
        clock.advanceMinutes(30);
        assertEquals(LocalDateTime.of(2026, 12, 10, 11, 0, 45, 123_000_000), time.now());
        assertEquals(LocalDateTime.of(2026, 12, 10, 11, 0), time.nowMinute());
    }

    /** Часы теста считают время в UTC: после 23:59 начинается новый день. */
    @Test
    @DisplayName("часы теста считают время в UTC: после 23:59 начинается новый день")
    void clockZone() {
        clock.set(LocalDateTime.of(2026, 12, 10, 23, 59, 0));
        clock.advanceMinutes(1);
        assertEquals(LocalDateTime.of(2026, 12, 11, 0, 0), time.now());
        assertEquals(LocalDate.of(2026, 12, 11), time.today());
        assertEquals(Instant.parse("2026-12-11T00:00:00Z"), clock.instant());
        assertEquals(LocalDateTime.of(2026, 12, 11, 0, 0), time.nowMinute());
        assertEquals(ZoneOffset.UTC, clock.getZone());
        assertEquals(clock, clock.withZone(ZoneId.of("Europe/Moscow")));
    }

}
