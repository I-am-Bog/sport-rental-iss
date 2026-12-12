package com.sportrental.service;

import com.sportrental.exception.ItemNotAvailableException;
import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.exception.ResourceNotFoundException;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.InventoryItem.Condition;
import com.sportrental.model.InventoryItem.Status;
import com.sportrental.model.Rental;
import com.sportrental.service.RentalService.Estimate;
import com.sportrental.testsupport.Security;
import com.sportrental.testsupport.it.Database;
import com.sportrental.testsupport.it.ServiceIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.sportrental.model.Rental.Status.BOOKED;
import static com.sportrental.model.Rental.Status.EXPIRED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RentalService} на настоящей базе с демонстрационными данными: выдача брони
 * с платежом, прием просроченной аренды со штрафом, лимит броней, освобождение истекших
 * броней, доступ к чужой аренде и две одновременные выдачи одной брони.
 *
 * <p>Часы приложения остановлены на {@link Database#NOW}, сроки демо-аренд известны заранее:
 * бронь BOARD-003 — от «сейчас + 26 ч» до «сейчас + 50 ч», бронь ROLL-003 — до «сейчас + 9 ч»,
 * аренда SKATE-002 просрочена на 6 часов, BIKE-002 выдана до «сейчас + 19 ч».
 */
class RentalServiceIT extends ServiceIntegrationTestBase {

    private static final LocalDateTime NOW = Database.NOW;
    private static final Pageable FIRST = PageRequest.of(0, 20);
    private static final String BOARD = "BOARD-003";
    private static final String ROLL = "ROLL-003";
    private static final String SKATE = "SKATE-002";
    private static final String BIKE = "BIKE-002";

    @Autowired
    private PlatformTransactionManager transactionManager;

    /**
     * Загружает демонстрационные данные приложения перед каждым тестом, предварительно очистив таблицы. Сроки
     * демо-аренд отсчитаны от остановленных часов приложения, поэтому известны заранее.
     */
    @BeforeEach
    void demo() {
        database.demoData();
    }

    /** Выдача брони пересчитывает стоимость от выдачи и записывает платеж. */
    @Test
    @DisplayName("выдача брони пересчитывает стоимость от выдачи и записывает платеж")
    void issueRecordsPayment() {
        Security.login("staff", "STAFF");
        long id = rental(ROLL, "BOOKED");

        Rental rental = rentalService.issue(id, "staff");

        assertEquals(Rental.Status.ACTIVE, rental.getStatus());
        assertEquals(NOW, rental.getStartTime(), "время выдачи — текущее");
        assertEquals(1L, paymentsOf(id, "RENT"), "платеж за аренду записан один раз");
        assertEquals(new BigDecimal("700.00"), amountOf(id, "RENT"),
                "4 часа по 200 стоят дороже суток — берется цена суток");
        assertEquals("ACTIVE", statusOf(id));
        assertEquals(1L, rentalService.search(null, BOOKED, null, FIRST).getTotalElements(),
                "вторая бронь осталась бронью");
        OperationNotAllowedException repeated = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.issue(id, "staff"), "повторная выдача отклоняется");
        assertEquals("Инвентарь уже выдан, повторная выдача не нужна", repeated.getMessage());
        assertEquals(1L, paymentsOf(id, "RENT"), "повторная выдача не создает второй платеж");
    }

    /** Прием просроченной аренды начисляет штраф за 6 часов и меняет статус единицы. */
    @Test
    @DisplayName("прием просроченной аренды начисляет штраф за 6 часов и меняет статус единицы")
    void lateReturnAddsFee() {
        Security.login("staff", "STAFF");
        long id = rental(SKATE, "ACTIVE");
        BigDecimal fee = new BigDecimal("200").multiply(rentalService.lateFeeFactor())
                .multiply(BigDecimal.valueOf(6));
        // страница приема считает штраф для аренды, загруженной тем же запросом (сеанс открыт)
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Rental open = rentalService.getActive(id);
            assertEquals(0, fee.setScale(2).compareTo(rentalService.lateFeeAt(open, NOW)),
                    "подсказка в форме приема считает тот же штраф");
        });
        assertEquals(new BigDecimal("1.5"), rentalService.lateFeeFactor(), "коэффициент K из настроек");

        Rental rental = rentalService.returnItem(id, null, Condition.GOOD, Status.IN_REPAIR, null);

        assertEquals(Rental.Status.RETURNED, rental.getStatus());
        assertEquals(NOW, rental.getActualEnd());
        assertEquals(1L, paymentsOf(id, "LATE_FEE"));
        assertEquals(0, fee.setScale(2).compareTo(amountOf(id, "LATE_FEE")));
        assertEquals("IN_REPAIR", database.scalar(
                "SELECT status FROM inventory_items WHERE inventory_number = 'SKATE-002'"));
        assertThrows(OperationNotAllowedException.class, () -> rentalService.returnItem(id, null,
                Condition.GOOD, Status.AVAILABLE, null), "повторный прием отклоняется");
        assertEquals(1L, paymentsOf(id, "LATE_FEE"), "штраф не начисляется второй раз");
        assertThrows(OperationNotAllowedException.class, () -> rentalService.getActive(id),
                "страница приема не открывается для закрытой аренды");
    }

    /** У клиента не более пяти открытых броней. */
    @Test
    @DisplayName("у клиента не более пяти открытых броней")
    void bookingLimit() {
        Security.login("client", "CLIENT");
        long item = freeItem();
        assertEquals(1, rentalService.openBookings(clientCustomer()), "в демо-данных одна бронь клиента");
        for (int booking = 0; booking < 4; booking++) {
            LocalDateTime start = NOW.plusHours(100 + 10L * booking);
            assertEquals(BOOKED, rentalService.book(item, start, start.plusHours(1), "client").getStatus());
        }
        assertEquals(5, rentalService.openBookings(clientCustomer()));

        OperationNotAllowedException full = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.book(item, NOW.plusHours(150), NOW.plusHours(151), "client"));
        assertTrue(full.getMessage().contains("уже 5 открытых броней"), full.getMessage());
        assertEquals(21, database.count("rentals"), "шестая бронь не сохранена");
    }

    /** Занятая на срок, неисправная единица и прошедшее время отклоняются. */
    @Test
    @DisplayName("занятая на срок, неисправная единица и прошедшее время отклоняются")
    void bookingsAreRejected() {
        Security.login("client", "CLIENT");

        ItemNotAvailableException busy = assertThrows(ItemNotAvailableException.class,
                () -> rentalService.book(item(BOARD), NOW.plusHours(27), NOW.plusHours(28), "client"));
        assertTrue(busy.getMessage().contains("уже занята на выбранный срок"), busy.getMessage());
        ItemNotAvailableException broken = assertThrows(ItemNotAvailableException.class,
                () -> rentalService.book(item("SKI-005"), NOW.plusHours(27), NOW.plusHours(28), "client"));
        assertTrue(broken.getMessage().contains("сейчас не выдается"), broken.getMessage());
        OperationNotAllowedException past = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.book(freeItem(), NOW.minusHours(2), NOW, "client"));
        assertTrue(past.getMessage().contains("не могут быть раньше текущего времени"), past.getMessage());
        assertEquals(17, database.count("rentals"), "ни одна из отклоненных заявок не сохранена");
    }

    /** Клиенту открыта только его собственная аренда. */
    @Test
    @DisplayName("клиенту открыта только его собственная аренда")
    void foreignRentalIsClosed() {
        Security.login("client", "CLIENT");
        long foreign = rental(SKATE, "ACTIVE");
        long own = rental(BOARD, "BOOKED");

        assertThrows(AccessDeniedException.class, () -> rentalService.get(foreign, "client"));
        assertThrows(AccessDeniedException.class, () -> rentalService.delete(foreign, "client"));
        assertThrows(AccessDeniedException.class,
                () -> rentalService.update(foreign, item(SKATE), NOW.plusHours(40), NOW.plusHours(42), "client"));
        assertEquals(own, rentalService.get(own, "client").getId());
        assertEquals(1L, rentalService.searchOwn("client", BOOKED, null, FIRST).getTotalElements());
        assertEquals(17, database.count("rentals"));
    }

    /** Истекшая бронь освобождает инвентарь, ее можно поправить и отменить, но не выдать. */
    @Test
    @DisplayName("истекшая бронь освобождает инвентарь, ее можно поправить и отменить, но не выдать")
    void expiredBooking() {
        Security.login("staff", "STAFF");
        // обе брони заканчиваются в прошлом: начались три часа назад, срок был час назад
        database.update("UPDATE rentals SET start_time = ?, planned_end = ? WHERE status = 'BOOKED'",
                NOW.minusHours(3), NOW.minusHours(1));

        assertEquals(2, rentalService.expireOverdue());
        assertEquals(0, rentalService.expireOverdue(), "повторный запуск ничего не закрывает");
        assertEquals(3L, rentalService.search(null, EXPIRED, null, FIRST).getTotalElements(),
                "две только что закрытые брони и одна истекшая из демо-данных");
        OperationNotAllowedException expired = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.issue(rental(ROLL, "EXPIRED"), "staff"));
        assertEquals("Срок бронирования истек. Измените срок брони или удалите ее", expired.getMessage());

        Security.logout();
        Security.login("client", "CLIENT");
        long id = rental(BOARD, "EXPIRED");
        assertEquals(0, rentalService.openBookings(clientCustomer()), "истекшая бронь лимит не занимает");
        assertTrue(rentalService.update(id, item(BOARD), NOW.plusHours(2), NOW.plusHours(4), "client"));

        Rental revived = rentalService.get(id, "client");
        assertEquals(BOOKED, revived.getStatus(), "поправленная бронь снова занимает место в лимите");
        assertEquals(new BigDecimal("600.00"), revived.getTotalCost(), "стоимость пересчитана: 2 часа по 300");
        assertEquals(1, rentalService.openBookings(clientCustomer()));

        rentalService.delete(id, "client");
        assertThrows(ResourceNotFoundException.class, () -> rentalService.get(id, "client"));
        assertEquals(16, database.count("rentals"));
    }

    /** Каталог получает отметки, чем занята каждая единица. */
    @Test
    @DisplayName("каталог получает отметки, чем занята каждая единица")
    void busyNotes() {
        Security.login("client", "CLIENT");
        long board = item(BOARD);
        long skate = item(SKATE);
        long bike = item(BIKE);

        Map<Long, String> notes = rentalService.busyNotes(List.of(board, skate, bike, item("SKI-005")));

        assertEquals(Map.of(board, "забронирована до 12.12.2026 12:00",
                skate, "не возвращена, срок был 10.12.2026 04:00",
                bike, "выдана до 11.12.2026 05:00"), notes);
        assertTrue(rentalService.busyNotes(List.of()).isEmpty());
        assertEquals(1, rentalService.openBookings(clientCustomer()));
        assertEquals(NOW, rentalService.currentTime());
        assertEquals(NOW.plusMonths(2), rentalService.bookingHorizon());
        assertEquals(5, rentalService.maxOpenBookings());
        assertEquals(2, rentalService.bookingHorizonMonths());
        long skateRental = rental(SKATE, "ACTIVE");
        var payments = rentalService.paymentsOf(List.of(skateRental));
        assertEquals(1, payments.size(), "карта платежей построена только для запрошенных аренд");
        assertEquals(1, payments.get(skateRental).size(), "у выданной аренды один платеж за аренду");
        assertTrue(rentalService.paymentsOf(List.of()).isEmpty(), "пустой список дает пустую карту");
    }

    /** Предварительный расчет считает стоимость и проверяет срок. */
    @Test
    @DisplayName("предварительный расчет считает стоимость и проверяет срок")
    void preview() {
        Security.login("client", "CLIENT");
        long board = item(BOARD);
        long own = rental(BOARD, "BOOKED");

        Estimate hour = rentalService.preview(board, NOW.plusHours(27), NOW.plusHours(28), own, "client");
        assertEquals(new BigDecimal("300.00"), hour.total());
        assertEquals(0, hour.fullDays());
        assertEquals(1, hour.restHours());
        assertFalse(hour.restUsesDayPrice());

        Estimate day = rentalService.preview(board, NOW.plusHours(60), NOW.plusHours(85), own, "client");
        assertEquals(new BigDecimal("1500.00"), day.total(), "сутки и еще один час");
        assertEquals(1, day.fullDays());
        assertEquals(1, day.restHours());

        OperationNotAllowedException past = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.preview(board, NOW.minusHours(1), NOW.plusHours(2), null, "client"));
        assertTrue(past.getMessage().contains("не могут быть раньше текущего времени"), past.getMessage());
        OperationNotAllowedException longTerm = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.preview(board, NOW.plusHours(1), NOW.plusDays(31), null, "client"));
        assertTrue(longTerm.getMessage().contains("не может превышать 30 суток"), longTerm.getMessage());
        OperationNotAllowedException far = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.preview(board, NOW.plusMonths(3), NOW.plusMonths(3).plusHours(1), null, "client"));
        assertTrue(far.getMessage().contains("Бронировать можно не позднее чем за"), far.getMessage());
        OperationNotAllowedException empty = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.preview(board, null, null, null, "client"));
        assertTrue(empty.getMessage().contains("Укажите дату и время"), empty.getMessage());
        assertThrows(ItemNotAvailableException.class,
                () -> rentalService.preview(board, NOW.plusHours(27), NOW.plusHours(28), null, "client"),
                "новая бронь на занятый срок не проходит");
        OperationNotAllowedException finished = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.preview(board, NOW.plusHours(27), NOW.plusHours(20), own, "client"),
                "окончание раньше начала не проходит");
        assertTrue(finished.getMessage().contains("позже начала"), finished.getMessage());

        Security.logout();
        Security.login("staff", "STAFF");
        OperationNotAllowedException issued = assertThrows(OperationNotAllowedException.class,
                () -> rentalService.preview(board, NOW.plusHours(27), NOW.plusHours(28),
                        rental(BIKE, "ACTIVE"), "staff"));
        assertEquals("Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять",
                issued.getMessage());
        assertEquals(17, database.count("rentals"), "расчет ничего не сохраняет");
    }

    /**
     * Две одновременные выдачи одной брони: выдается один раз, платеж один.
     *
     * @throws Exception если поток прерван во время ожидания или задача выдачи упала с другой ошибкой
     */
    @Test
    @DisplayName("две одновременные выдачи одной брони: выдается один раз, платеж один")
    void concurrentIssue() throws Exception {
        long id = rental(ROLL, "BOOKED");
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Object> attempt = () -> {
            Security.login("staff", "STAFF");
            try {
                start.await(10, TimeUnit.SECONDS);
                return rentalService.issue(id, "staff");
            } catch (OperationNotAllowedException ex) {
                return ex;
            } finally {
                Security.logout();
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = pool.submit(attempt);
            Future<Object> second = pool.submit(attempt);
            List<Object> results = List.of(first.get(60, TimeUnit.SECONDS), second.get(60, TimeUnit.SECONDS));

            assertEquals(1, results.stream().filter(Rental.class::isInstance).count(), "успела одна выдача");
            assertEquals(1, results.stream().filter(OperationNotAllowedException.class::isInstance).count());
            assertEquals("ACTIVE", statusOf(id));
            assertEquals(1L, paymentsOf(id, "RENT"), "платеж за аренду записан один раз");
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Находит номер аренды единицы с заданным инвентарным номером и статусом.
     *
     * @param number инвентарный номер единицы, аренда которой ищется
     * @param status статус аренды в базе, например BOOKED
     * @return номер аренды
     */
    private long rental(String number, String status) {
        return id("SELECT r.id FROM rentals r JOIN inventory_items i ON i.id = r.item_id "
                + "WHERE i.inventory_number = ? AND r.status = ?", number, status);
    }

    /**
     * Читает из базы номер единицы инвентаря по ее инвентарному номеру.
     *
     * @param number инвентарный номер единицы
     * @return номер единицы инвентаря
     */
    private long item(String number) {
        return id("SELECT id FROM inventory_items WHERE inventory_number = ?", number);
    }

    /**
     * Находит первую по номеру единицу со статусом «Доступна», у которой нет ни брони, ни выданной аренды.
     *
     * @return номер свободной единицы инвентаря
     */
    private long freeItem() {
        return id("SELECT i.id FROM inventory_items i WHERE i.status = 'AVAILABLE' "
                + "AND NOT EXISTS (SELECT 1 FROM rentals r WHERE r.item_id = i.id "
                + "AND r.status IN ('BOOKED', 'ACTIVE')) ORDER BY i.id LIMIT 1");
    }

    /**
     * Читает из базы номер карточки клиента, привязанной к демо-учетной записи client.
     *
     * @return номер карточки клиента
     */
    private long clientCustomer() {
        return id("SELECT customer_id FROM users WHERE login = 'client'");
    }

    /**
     * Выполняет запрос, возвращающий одно число, и превращает результат в значение типа long.
     *
     * @param sql текст запроса с вопросами вместо значений
     * @param args значения для вопросов запроса, по порядку
     * @return значение первого столбца первой строки как число
     */
    private long id(String sql, Object... args) {
        return (long) database.scalar(sql, args);
    }

    /**
     * Читает статус аренды прямо из базы, минуя сервис.
     *
     * @param rental номер аренды
     * @return статус аренды в базе, например ACTIVE
     */
    private String statusOf(long rental) {
        return (String) database.scalar("SELECT status FROM rentals WHERE id = ?", rental);
    }

    /**
     * Считает в базе платежи аренды заданного вида.
     *
     * @param rental номер аренды
     * @param kind вид платежа в базе, например RENT или LATE_FEE
     * @return число платежей
     */
    private long paymentsOf(long rental, String kind) {
        return id("SELECT count(*) FROM payments WHERE rental_id = ? AND kind = ?", rental, kind);
    }

    /**
     * Читает из базы сумму платежа аренды заданного вида.
     *
     * @param rental номер аренды
     * @param kind вид платежа в базе, например RENT или LATE_FEE
     * @return сумма платежа
     */
    private BigDecimal amountOf(long rental, String kind) {
        return (BigDecimal) database.scalar(
                "SELECT amount FROM payments WHERE rental_id = ? AND kind = ?", rental, kind);
    }

}
