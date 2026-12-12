package com.sportrental.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static com.sportrental.testsupport.Fixtures.category;
import static com.sportrental.testsupport.Fixtures.customer;
import static com.sportrental.testsupport.Fixtures.item;
import static com.sportrental.testsupport.Fixtures.rental;
import static com.sportrental.testsupport.Fixtures.role;
import static com.sportrental.testsupport.Fixtures.user;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверка правил аренды, которые вычисляются по ее статусу и срокам. */
class RentalTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 10, 10, 0);
    private static final LocalDateTime END = START.plusDays(1);

    private final Rental rental = rental(1L, customer(5L, "Иванов Пётр Сергеевич"),
            item(101L, "SKI-001", "Горные лыжи Salomon", category(1L, "Лыжи")), START, END, Rental.Status.BOOKED);

    /** Новая аренда начинается со статусом брони и нулевой стоимостью. */
    @Test
    @DisplayName("новая аренда начинается со статусом брони и нулевой стоимостью")
    void defaults() {
        Rental fresh = new Rental();
        assertEquals(Rental.Status.BOOKED, fresh.getStatus());
        assertEquals(BigDecimal.ZERO, fresh.getTotalCost());
        assertNull(fresh.getId());
        assertNull(fresh.getCustomer());
        assertNull(fresh.getItem());
        assertNull(fresh.getStaffUser());
        assertNull(fresh.getStartTime());
        assertNull(fresh.getPlannedEnd());
        assertNull(fresh.getActualEnd());
    }

    /** Поля аренды сохраняются и читаются. */
    @Test
    @DisplayName("поля аренды сохраняются и читаются")
    void fields() {
        User staff = user(2L, "staff", role(Role.STAFF), null);
        LocalDateTime actualEnd = END.plusHours(2);
        rental.setStaffUser(staff);
        rental.setActualEnd(actualEnd);
        rental.setStatus(Rental.Status.RETURNED);
        rental.setTotalCost(new BigDecimal("1200.00"));
        rental.setStartTime(START.plusHours(1));
        rental.setPlannedEnd(END.plusHours(1));
        assertSame(staff, rental.getStaffUser());
        assertEquals(actualEnd, rental.getActualEnd());
        assertEquals(Rental.Status.RETURNED, rental.getStatus());
        assertEquals(new BigDecimal("1200.00"), rental.getTotalCost());
        assertEquals(START.plusHours(1), rental.getStartTime());
        assertEquals(END.plusHours(1), rental.getPlannedEnd());
    }

    /** Группа тестов «открыта ли аренда». */
    @Nested
    @DisplayName("открыта ли аренда")
    class Open {

        /** Бронь и выданный инвентарь открыты, возвращенный и истекший — нет. */
        @Test
        @DisplayName("бронь и выданный инвентарь открыты, возвращенный и истекший — нет")
        void isOpen() {
            rental.setStatus(Rental.Status.BOOKED);
            assertTrue(rental.isOpen());
            rental.setStatus(Rental.Status.ACTIVE);
            assertTrue(rental.isOpen());
            rental.setStatus(Rental.Status.RETURNED);
            assertFalse(rental.isOpen());
            rental.setStatus(Rental.Status.EXPIRED);
            assertFalse(rental.isOpen());
        }

        /** Менять срок можно только у брони или истекшей брони. */
        @Test
        @DisplayName("менять срок можно только у брони или истекшей брони")
        void isEditable() {
            rental.setStatus(Rental.Status.BOOKED);
            assertTrue(rental.isEditable());
            rental.setStatus(Rental.Status.EXPIRED);
            assertTrue(rental.isEditable());
            rental.setStatus(Rental.Status.ACTIVE);
            assertFalse(rental.isEditable());
            rental.setStatus(Rental.Status.RETURNED);
            assertFalse(rental.isEditable());
        }

        /** Выданный инвентарь считается просроченным с планового срока возврата. */
        @Test
        @DisplayName("выданный инвентарь считается просроченным с планового срока возврата")
        void isOverdue() {
            rental.setStatus(Rental.Status.ACTIVE);
            assertFalse(rental.isOverdue(START));
            assertFalse(rental.isOverdue(END.minusSeconds(1)));
            assertTrue(rental.isOverdue(END));
            assertTrue(rental.isOverdue(END.plusDays(3)));

            rental.setStatus(Rental.Status.BOOKED);
            assertFalse(rental.isOverdue(END));
        }

        /** Выданный инвентарь остается у клиента после планового срока, пока его не примут. */
        @Test
        @DisplayName("выданный инвентарь остается у клиента после планового срока, пока его не примут")
        void isRunningAt() {
            rental.setStatus(Rental.Status.ACTIVE);
            assertFalse(rental.isRunningAt(START.minusSeconds(1)));
            assertTrue(rental.isRunningAt(START));
            assertTrue(rental.isRunningAt(END));
            assertTrue(rental.isRunningAt(END.plusDays(1)));

            rental.setStatus(Rental.Status.BOOKED);
            assertFalse(rental.isRunningAt(START.minusSeconds(1)));
            assertTrue(rental.isRunningAt(START));
            assertTrue(rental.isRunningAt(END.minusSeconds(1)));
            assertFalse(rental.isRunningAt(END));

            rental.setStatus(Rental.Status.RETURNED);
            assertFalse(rental.isRunningAt(START));
        }
    }

    /** Статусы аренды имеют русские названия. */
    @Test
    @DisplayName("статусы аренды имеют русские названия")
    void labels() {
        assertEquals("Забронирована", Rental.Status.BOOKED.getLabel());
        assertEquals("Выдана", Rental.Status.ACTIVE.getLabel());
        assertEquals("Возвращена", Rental.Status.RETURNED.getLabel());
        assertEquals("Истекла", Rental.Status.EXPIRED.getLabel());
        assertEquals(4, Rental.Status.values().length);
    }

}
