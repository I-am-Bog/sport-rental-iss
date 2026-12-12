package com.sportrental.job;

import com.sportrental.service.RentalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Проверка задания, закрывающего забытые брони при запуске приложения и по расписанию. */
@ExtendWith(MockitoExtension.class)
class BookingCleanupJobTest {

    @Mock private RentalService rentalService;

    private BookingCleanupJob job;

    /** Создает задание закрытия истекших броней с заглушкой службы аренды. */
    @BeforeEach
    void setUp() {
        job = new BookingCleanupJob(rentalService);
    }

    /** При запуске приложения брони, истекшие за время простоя, закрываются. */
    @Test
    @DisplayName("при запуске приложения брони, истекшие за время простоя, закрываются")
    void onStartup() {
        when(rentalService.expireOverdue()).thenReturn(3);
        job.onStartup();
        verify(rentalService).expireOverdue();
    }

    /** Ежедневный запуск закрывает брони, даже если закрывать нечего. */
    @Test
    @DisplayName("ежедневный запуск закрывает брони, даже если закрывать нечего")
    void daily() {
        when(rentalService.expireOverdue()).thenReturn(0);
        job.daily();
        verify(rentalService).expireOverdue();
    }

    /** Каждый запуск задания вызывает закрытие брони один раз. */
    @Test
    @DisplayName("каждый запуск задания вызывает закрытие брони один раз")
    void eachRunClosesOnce() {
        job.onStartup();
        job.daily();
        verify(rentalService, times(2)).expireOverdue();
    }

}
