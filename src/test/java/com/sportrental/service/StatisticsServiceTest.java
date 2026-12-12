package com.sportrental.service;

import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.model.User;
import com.sportrental.repository.PaymentRepository;
import com.sportrental.repository.RentalRepository;
import com.sportrental.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static com.sportrental.testsupport.Fixtures.role;
import static com.sportrental.testsupport.Fixtures.user;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка статистики за период: состав показателей для администратора и сотрудника,
 * среднее время аренды и подготовка данных для диаграммы.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StatisticsServiceTest {

    /** Нижняя граница не включается, поэтому период расширяется до начала следующих суток. */
    private static final LocalDate FROM = LocalDate.of(2026, 12, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 10);
    private static final LocalDateTime FROM_TIME = FROM.atStartOfDay();
    private static final LocalDateTime TO_TIME = LocalDate.of(2026, 12, 11).atStartOfDay();

    @Mock private RentalRepository rentalRepository;
    @Mock private UserRepository userRepository;
    @Mock private PaymentRepository paymentRepository;

    private StatisticsService service;

    private User admin;
    private User worker;

    /** Строка агрегата «категория — число аренд» в том виде, в каком ее возвращает запрос. */
    private record Count(String getCategory, Long getRentals) implements RentalRepository.CategoryCount {
    }

    /**
     * Создает проверяемую службу статистики с заглушками трех хранилищ и готовит учетные записи admin и staff,
     * которые заглушки находят по логину.
     */
    @BeforeEach
    void setUp() {
        service = new StatisticsService(rentalRepository, userRepository, paymentRepository);
        admin = user(1L, "admin", role(Role.ADMIN), null);
        worker = user(2L, "staff", role(Role.STAFF), null);
        when(userRepository.findByLogin("admin")).thenReturn(Optional.of(admin));
        when(userRepository.findByLogin("staff")).thenReturn(Optional.of(worker));
    }

    /**
     * Собирает строку результата запроса сроков завершенных аренд: время начала и фактический возврат.
     *
     * @param start время начала аренды
     * @param end время фактического возврата
     * @return строка из двух значений в том виде, в каком ее возвращает запрос
     */
    private static Object[] rental(LocalDateTime start, LocalDateTime end) {
        return new Object[]{start, end};
    }

    /** Группа тестов «показатели администратора». */
    @Nested
    @DisplayName("показатели администратора")
    class Admin {

        /** За период собираются все показатели. */
        @Test
        @DisplayName("за период собираются все показатели")
        void collect() {
            when(userRepository.count()).thenReturn(12L);
            when(paymentRepository.sumAmountBetween(FROM_TIME, TO_TIME)).thenReturn(new BigDecimal("5000.50"));
            when(rentalRepository.findStartAndEndByStatus(Rental.Status.RETURNED, FROM_TIME, TO_TIME))
                    .thenReturn(List.<Object[]>of(
                            rental(LocalDateTime.of(2026, 12, 1, 10, 0), LocalDateTime.of(2026, 12, 1, 11, 40)),
                            rental(LocalDateTime.of(2026, 12, 5, 12, 0), LocalDateTime.of(2026, 12, 5, 13, 0))));
            when(rentalRepository.countRentalsByCategory(FROM_TIME, TO_TIME, Rental.Status.EXPIRED))
                    .thenReturn(List.of(new Count("Лыжи", 4L), new Count("Коньки", 2L)));

            StatisticsService.Summary summary = service.collect(FROM, TO, " ADMIN ");

            assertEquals(FROM, summary.from());
            assertEquals(TO, summary.to());
            assertEquals(12L, summary.userCount());
            assertEquals(new BigDecimal("5000.50"), summary.revenue());
            assertEquals(80L, summary.averageMinutes());
            assertEquals(List.of(new StatisticsService.CategoryCount("Лыжи", 4),
                    new StatisticsService.CategoryCount("Коньки", 2)), summary.categories());
        }

        /** Если платежей не было, выручка равна нулю, а не отсутствует. */
        @Test
        @DisplayName("если платежей не было, выручка равна нулю, а не отсутствует")
        void noRevenue() {
            when(paymentRepository.sumAmountBetween(FROM_TIME, TO_TIME)).thenReturn(null);
            assertEquals(BigDecimal.ZERO, service.collect(FROM, TO, "admin").revenue());
        }

        /** Без завершенных аренд среднее время не определено, диаграмма пуста. */
        @Test
        @DisplayName("без завершенных аренд среднее время не определено, диаграмма пуста")
        void noReturnedRentals() {
            when(rentalRepository.findStartAndEndByStatus(Rental.Status.RETURNED, FROM_TIME, TO_TIME))
                    .thenReturn(List.of());
            when(rentalRepository.countRentalsByCategory(FROM_TIME, TO_TIME, Rental.Status.EXPIRED))
                    .thenReturn(List.of());

            StatisticsService.Summary summary = service.collect(FROM, TO, "admin");
            assertNull(summary.averageMinutes());
            assertTrue(summary.categories().isEmpty());
        }
    }

    /** Группа тестов «среднее время аренды». */
    @Nested
    @DisplayName("среднее время аренды")
    class Average {

        /**
         * Настраивает заглушку хранилища возвращать заданные строки со сроками завершенных аренд за период с 1 по 10
         * декабря 2026 года.
         *
         * @param rows строки результата запроса: время начала и фактический возврат
         */
        private void durations(List<Object[]> rows) {
            when(rentalRepository.findStartAndEndByStatus(Rental.Status.RETURNED, FROM_TIME, TO_TIME))
                    .thenReturn(rows);
        }

        /** Среднее округляется до целых минут: 203 минуты на две аренды дают 102. */
        @Test
        @DisplayName("среднее округляется до целых минут: 203 минуты на две аренды дают 102")
        void roundsUp() {
            durations(List.<Object[]>of(
                    rental(LocalDateTime.of(2026, 12, 2, 10, 0), LocalDateTime.of(2026, 12, 2, 11, 40)),
                    rental(LocalDateTime.of(2026, 12, 2, 12, 0), LocalDateTime.of(2026, 12, 2, 13, 43))));
            assertEquals(102L, service.collect(FROM, TO, "admin").averageMinutes());
        }

        /** 305 минут на две аренды дают 153, а 0 и 5 минут — 3. */
        @Test
        @DisplayName("305 минут на две аренды дают 153, а 0 и 5 минут — 3")
        void otherSums() {
            durations(List.<Object[]>of(
                    rental(LocalDateTime.of(2026, 12, 2, 10, 0), LocalDateTime.of(2026, 12, 2, 12, 30)),
                    rental(LocalDateTime.of(2026, 12, 3, 10, 0), LocalDateTime.of(2026, 12, 3, 12, 35))));
            assertEquals(153L, service.collect(FROM, TO, "admin").averageMinutes());

            durations(List.<Object[]>of(
                    rental(LocalDateTime.of(2026, 12, 2, 10, 0), LocalDateTime.of(2026, 12, 2, 10, 0)),
                    rental(LocalDateTime.of(2026, 12, 3, 10, 0), LocalDateTime.of(2026, 12, 3, 10, 5))));
            assertEquals(3L, service.collect(FROM, TO, "admin").averageMinutes());
        }

        /** Длительность в минутах без учета секунд. */
        @Test
        @DisplayName("длительность в минутах без учета секунд")
        void wholeMinutes() {
            durations(List.<Object[]>of(
                    rental(LocalDateTime.of(2026, 12, 2, 10, 0, 0), LocalDateTime.of(2026, 12, 3, 10, 1, 59))));
            assertEquals(1441L, service.collect(FROM, TO, "admin").averageMinutes());
        }
    }

    /** Группа тестов «права на показатели». */
    @Nested
    @DisplayName("права на показатели")
    class Access {

        /** Сотруднику число пользователей и выручка не читаются. */
        @Test
        @DisplayName("сотруднику число пользователей и выручка не читаются")
        void staff() {
            StatisticsService.Summary summary = service.collect(FROM, TO, "staff");
            assertNull(summary.userCount());
            assertNull(summary.revenue());
            verify(userRepository, never()).count();
            verify(paymentRepository, never()).sumAmountBetween(any(), any());
        }

        /** Неизвестный и пустой логин дают те же права, что и сотрудник. */
        @Test
        @DisplayName("неизвестный и пустой логин дают те же права, что и сотрудник")
        void unknownLogin() {
            assertNull(service.collect(FROM, TO, "nobody").userCount());
            assertNull(service.collect(FROM, TO, null).userCount());
            verify(userRepository).findByLogin("nobody");
            verify(userRepository).findByLogin("");
        }
    }

    /** Группа тестов «подготовка к показу». */
    @Nested
    @DisplayName("подготовка к показу")
    class Formatting {

        /** Число минут превращается в часы и минуты. */
        @Test
        @DisplayName("число минут превращается в часы и минуты")
        void formatDuration() {
            assertEquals("12 ч 30 мин", StatisticsService.formatDuration(750L));
            assertEquals("0 ч 45 мин", StatisticsService.formatDuration(45L));
            assertEquals("2 ч 0 мин", StatisticsService.formatDuration(120L));
            assertEquals("0 ч 0 мин", StatisticsService.formatDuration(0L));
            assertEquals("нет данных", StatisticsService.formatDuration(null));
        }

        /** Период по умолчанию — 30 дней. */
        @Test
        @DisplayName("период по умолчанию — 30 дней")
        void defaultPeriod() {
            assertEquals(30, StatisticsService.DEFAULT_PERIOD_DAYS);
        }
    }

}
