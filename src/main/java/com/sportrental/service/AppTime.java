package com.sportrental.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Общий источник текущего времени для всего приложения. Прямые обращения к часам
 * (LocalDateTime.now и подобные) в коде не используются: там, где нужно текущее время,
 * вызывается этот сервис. В тестах он создается с часами, у которых время зафиксировано.
 */
@Component
public class AppTime {

    private final Clock clock;

    /**
     * Создает источник времени по указанным часам. Приложение передает системные часы, а тесты — часы с
     * зафиксированным временем, чтобы текущее время было предсказуемым.
     *
     * @param clock часы, по которым определяется текущее время
     */
    public AppTime(Clock clock) {
        this.clock = clock;
    }

    /**
     * Текущие дата и время.
     *
     * @return текущие дата и время по часам приложения
     */
    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /**
     * Текущая дата.
     *
     * @return текущая дата по часам приложения
     */
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /**
     * Текущее время без секунд: такое значение удобно сохранять в аренде и платежах.
     *
     * @return текущие дата и время по часам приложения с отброшенными секундами и наносекундами
     */
    public LocalDateTime nowMinute() {
        return now().withSecond(0).withNano(0);
    }

}
