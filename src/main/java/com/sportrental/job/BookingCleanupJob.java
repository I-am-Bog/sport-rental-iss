package com.sportrental.job;

import com.sportrental.service.RentalService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Ежедневное закрытие забытых броней. Бронь, которую никто не забрал до конца срока,
 * получает статус «Истекла» и освобождает инвентарь. Задача запускается по расписанию
 * раз в сутки и дополнительно при запуске приложения, чтобы брони, истекшие за время
 * простоя, не оставались открытыми. Статус ставится и при открытии страниц аренд, поэтому
 * ожидать суток не нужно.
 */
@Component
public class BookingCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(BookingCleanupJob.class);

    private final RentalService rentalService;

    /**
     * Создает задачу и получает сервис, который закрывает истекшие брони.
     *
     * @param rentalService сервис аренд с методом закрытия истекших броней
     */
    public BookingCleanupJob(RentalService rentalService) {
        this.rentalService = rentalService;
    }

    /** Закрывает брони, срок которых истек, пока приложение не работало. */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        closeExpired("при запуске");
    }

    /** Каждый день в 00:10 закрывает брони, закончившиеся за прошедшие сутки. */
    @Scheduled(cron = "0 10 0 * * *")
    public void daily() {
        closeExpired("по расписанию");
    }

    /**
     * Закрывает истекшие брони через службу аренд и записывает в журнал число закрытых броней, если оно не ноль.
     *
     * @param reason пометка причины запуска, например «при запуске» или «по расписанию»; попадает в запись журнала
     */
    private void closeExpired(String reason) {
        int closed = rentalService.expireOverdue();
        if (closed > 0) {
            log.info("Закрыто истекших броней ({}): {}", reason, closed);
        }
    }

}
