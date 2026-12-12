package com.sportrental.testsupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Часы для тестов с управляемым временем. Приложение берет текущее время только через
 * {@link com.sportrental.service.AppTime}, поэтому тест создает этот сервис с такими часами
 * и сам решает, «который сейчас час»: проверки сроков брони не зависят от реального времени.
 */
public final class TestClock extends Clock {

    private final LocalDateTime start;
    private volatile Instant instant;
    private volatile LocalDateTime now;

    /**
     * Создает часы, остановленные на заданном моменте; к нему их возвращает reset. Часы всегда идут по UTC, другой
     * пояс через withZone запросить нельзя.
     *
     * @param start момент, который часы показывают после создания и после reset
     */
    public TestClock(LocalDateTime start) {
        this.start = start;
        this.now = start;
        this.instant = start.toInstant(ZoneOffset.UTC);
    }

    /**
     * Момент, на котором часы были созданы.
     *
     * @return время создания часов, к которому возвращает reset
     */
    public LocalDateTime start() {
        return start;
    }

    /**
     * Текущий момент на часах.
     *
     * @return текущий момент часов; его меняют set, advance, advanceMinutes и reset
     */
    public LocalDateTime now() {
        return now;
    }

    /**
     * Переводит часы на указанный момент.
     *
     * @param moment новое текущее время часов
     */
    public void set(LocalDateTime moment) {
        now = moment;
        instant = moment.toInstant(ZoneOffset.UTC);
    }

    /** Возвращает часы к моменту создания: общий для нескольких тестов экземпляр не переносит время между ними. */
    public void reset() {
        set(start);
    }

    /**
     * Переводит часы вперед на заданный интервал.
     *
     * @param duration интервал, который прибавляется к текущему времени часов
     */
    public void advance(Duration duration) {
        set(now.plus(duration));
    }

    /**
     * Переводит часы вперед на заданное число минут.
     *
     * @param minutes число минут, которое прибавляется к текущему времени часов
     */
    public void advanceMinutes(long minutes) {
        advance(Duration.ofMinutes(minutes));
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return instant;
    }

}
