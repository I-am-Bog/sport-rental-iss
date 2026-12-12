package com.sportrental.e2e;

import com.sportrental.testsupport.e2e.Page;
import com.sportrental.testsupport.e2e.WebClient;
import com.sportrental.testsupport.it.Database;
import com.sportrental.testsupport.it.EndToEndTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;

import static com.sportrental.testsupport.e2e.Forms.error;
import static com.sportrental.testsupport.e2e.Forms.form;
import static com.sportrental.testsupport.e2e.Forms.shows;
import static com.sportrental.testsupport.e2e.Forms.success;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Формы аренд в нештатных ситуациях через настоящие HTTP-запросы на демонстрационной базе:
 * подстановка сроков и параметров в страницу формы, предварительный расчет без сохранения, ошибки заполнения,
 * отказы службы (занятая единица, неверный срок, поврежденный инвентарь), сохранение без изменений и
 * выделенная аренда, которую нельзя отменить.
 *
 * <p>Часы приложения остановлены на {@link Database#NOW} (10.12.2026 10:00), поэтому сроки известны
 * заранее: бронь на сноуборде BOARD-003 стоит на 11.12 12:00 – 12.12 12:00, аренда велосипеда BIKE-002
 * выдана в 05:00 с плановым возвратом через сутки.
 */
class RentalFormsIT extends EndToEndTestBase {

    private static final String SAVED = "Изменения сохранены";
    private static final String BUSY = "уже занята на выбранный срок";
    private static final String WRONG_TERM = "Окончание аренды должно быть позже начала";
    private static final String ONLY_BOOKING = "Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять";

    /** Страницы форм: сроки по умолчанию, подстановка параметров адреса и испорченный параметр. */
    @Test
    @DisplayName("страницы форм аренды: сроки по умолчанию, параметры адреса и расчет в незаполненной форме")
    void formPages() {
        long free = freeItem();
        try (WebClient client = entered(CLIENT)) {
            Page book = client.get("/rentals/book");
            assertEquals(200, book.status, book.text());
            assertEquals("2026-12-10T11:00", book.value("start"), "бронь клиента начинается со следующего целого часа");
            assertEquals("2026-12-11T11:00", book.value("end"), "срок брони по умолчанию — сутки");

            Page broken = client.get("/rentals/book?itemId=abc");
            assertEquals(200, broken.status, "испорченный параметр адреса не ломает страницу");
            assertEquals("", broken.value("start"), "при ошибке в адресе сроки по умолчанию не подставляются");
        }
        try (WebClient staff = entered(STAFF)) {
            Page empty = staff.get("/rentals/new");
            assertEquals(200, empty.status);
            assertEquals("2026-12-10T10:00", empty.value("start"), "выдача сотрудником начинается с текущего времени");

            Page withStart = staff.get("/rentals/new?itemId=" + free + "&start=2026-12-10T12:00");
            assertEquals(200, withStart.status, "расчет стоимости выводится прямо в пустой форме");
            assertEquals("2026-12-11T12:00", withStart.value("end"), "срок по умолчанию отсчитывается от заданного начала");

            Page withEnd = staff.get("/rentals/new?itemId=" + free
                    + "&start=2026-12-10T12:00&end=2026-12-10T14:00");
            assertEquals("2026-12-10T14:00", withEnd.value("end"), "заданный срок не заменяется");

            assertEquals(200, staff.get("/rentals/new?start=2026-12-10T12:00&end=2026-12-10T14:00").status,
                    "без единицы инвентаря форма открывается");

            Page broken = staff.get("/rentals/new?itemId=abc");
            assertEquals(200, broken.status, "испорченный параметр адреса не ломает страницу");
            assertEquals("", broken.value("start"), "при ошибке в адресе сроки по умолчанию не подставляются");
        }
    }

    /** Сотрудник оформляет аренду: расчет и отказы ничего не создают, бронь на будущее время оформляется. */
    @Test
    @DisplayName("сотрудник оформляет аренду: расчет и отказы ничего не создают, бронь на будущее время оформляется")
    void staffCreate() {
        long ivanov = id("SELECT c.id FROM customers c JOIN users u ON u.customer_id = c.id WHERE u.login = ?",
                CLIENT);
        long free = freeItem();
        long board = item("BOARD-003");
        int payments = database.count("payments");
        try (WebClient staff = entered(STAFF)) {
            Page preview = staff.post("/rentals", form("customerId", String.valueOf(ivanov), "itemId", String.valueOf(free),
                    "start", "2026-12-10T10:00", "end", "2026-12-10T12:00", "preview", "1"));
            assertEquals(200, preview.status, "расчет показывается в форме, аренда не создается");
            assertEquals(17, database.count("rentals"));

            Page empty = staff.post("/rentals", form("customerId", String.valueOf(ivanov)));
            assertEquals(200, empty.status);
            shows(empty, "Выберите инвентарь");

            Page noCustomer = staff.post("/rentals", form("itemId", String.valueOf(free),
                    "start", "2026-12-10T10:00", "end", "2026-12-10T12:00"));
            assertEquals(200, noCustomer.status);
            shows(noCustomer, "Выберите клиента");

            Page wrongTerm = staff.post("/rentals", form("customerId", String.valueOf(ivanov),
                    "itemId", String.valueOf(free), "start", "2026-12-10T12:00", "end", "2026-12-10T10:00"));
            shows(wrongTerm, WRONG_TERM);

            Page tooLong = staff.post("/rentals", form("customerId", String.valueOf(ivanov),
                    "itemId", String.valueOf(free), "start", "2026-12-10T12:00", "end", "2027-01-20T12:00"));
            shows(tooLong, "Срок аренды не может превышать 30 суток");

            Page busy = staff.post("/rentals", form("customerId", String.valueOf(ivanov),
                    "itemId", String.valueOf(board), "start", "2026-12-11T16:00", "end", "2026-12-11T19:00"));
            shows(busy, BUSY);
            assertEquals(17, database.count("rentals"), "отказы ничего не сохраняют");

            Page booked = staff.post("/rentals", form("customerId", String.valueOf(ivanov),
                    "itemId", String.valueOf(free), "start", "2026-12-11T10:00", "end", "2026-12-11T12:00"));
            assertEquals(302, booked.status, booked.text());
            shows(staff.follow(booked), "Бронь на будущее время оформлена.");
            assertEquals(18, database.count("rentals"));
            assertEquals("BOOKED", database.scalar("SELECT status FROM rentals WHERE item_id = ? AND start_time = ?",
                    free, LocalDateTime.of(2026, 12, 11, 10, 0)), "будущая аренда сохраняется как бронь");
            assertEquals(payments, database.count("payments"), "бронь не создает платежей");
        }
    }

    /** Клиент бронирует: расчет занятой единицы и неверные сроки показывают отказ, бронь не создается. */
    @Test
    @DisplayName("клиент бронирует: расчет занятой единицы и неверные сроки показывают отказ")
    void clientBookingRefusals() {
        long free = freeItem();
        long board = item("BOARD-003");
        try (WebClient client = entered(CLIENT)) {
            Page busyPreview = client.post("/rentals/book", form("itemId", String.valueOf(board),
                    "start", "2026-12-11T16:00", "end", "2026-12-11T19:00", "preview", "1"));
            assertEquals(200, busyPreview.status);
            shows(busyPreview, BUSY);

            Page wrongTerm = client.post("/rentals/book", form("itemId", String.valueOf(free),
                    "start", "2026-12-11T12:00", "end", "2026-12-11T10:00"));
            shows(wrongTerm, WRONG_TERM);

            Page tooFar = client.post("/rentals/book", form("itemId", String.valueOf(free),
                    "start", "2027-03-01T10:00", "end", "2027-03-01T12:00"));
            shows(tooFar, "Бронировать можно не позднее чем за");

            Page unavailable = client.post("/rentals/book", form("itemId", String.valueOf(item("ROLL-004")),
                    "start", "2026-12-10T12:00", "end", "2026-12-10T14:00"));
            shows(unavailable, "сейчас не выдается");
            assertEquals(17, database.count("rentals"), "отказы ничего не сохраняют");
        }
    }

    /**
     * Клиент без карточки клиента: такая запись в базу могла попасть только минуя формы приложения. Страница
     * бронирования открывается без аварии, а попытка забронировать объясняется отказом.
     */
    @Test
    @DisplayName("клиент без карточки клиента открывает бронирование и получает отказ с пояснением")
    void clientWithoutCard() {
        database.update("INSERT INTO users (login, password_hash, role_id, customer_id, enabled, full_name) "
                + "SELECT 'nocard', password_hash, role_id, NULL, enabled, full_name FROM users WHERE login = ?", CLIENT);
        try (WebClient client = visitor()) {
            assertEquals("/", client.login("nocard", passwordOf(CLIENT)).location, "запись без карточки входит");
            Page book = client.get("/rentals/book");
            assertEquals(200, book.status, "страница бронирования открывается и без карточки клиента");

            Page refused = client.post("/rentals/book", form("itemId", String.valueOf(freeItem()),
                    "start", "2026-12-10T12:00", "end", "2026-12-10T14:00"));
            assertEquals(200, refused.status);
            shows(refused, "У учетной записи нет карточки клиента, обратитесь к сотруднику пункта");
            assertEquals(17, database.count("rentals"), "бронь без карточки клиента не создается");
        }
    }

    /** Изменение брони: данные в форму, расчет, ошибки, занятая единица и сохранение без изменений. */
    @Test
    @DisplayName("изменение брони: данные в форму, расчет, ошибки, занятая единица и сохранение без изменений")
    void editBooking() {
        long board = rental("BOARD-003", "BOOKED");
        long snowboard = item("BOARD-003");
        long rollers = item("ROLL-003");
        Timestamp start = Timestamp.valueOf(LocalDateTime.of(2026, 12, 11, 12, 0));
        try (WebClient staff = entered(STAFF)) {
            Page page = staff.get("/rentals/" + board + "/edit");
            assertEquals("2026-12-11T12:00", page.value("start"), "в форму подставляется срок брони");
            assertEquals("2026-12-12T12:00", page.value("end"));
            Page given = staff.get("/rentals/" + board + "/edit?itemId=" + snowboard);
            assertEquals("", given.value("start"), "если единица задана в адресе, срок брони не подставывается");
            Page broken = staff.get("/rentals/" + board + "/edit?itemId=abc");
            assertEquals(200, broken.status, "испорченный параметр адреса не ломает страницу");
            assertEquals("", broken.value("start"), "при ошибке в адресе данные брони не подставляются");

            Page preview = staff.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(snowboard),
                    "start", "2026-12-11T12:00", "end", "2026-12-12T12:00", "preview", "1"));
            assertEquals(200, preview.status, "расчет показывается в форме, брони не меняется");
            assertEquals(start, database.scalar("SELECT start_time FROM rentals WHERE id = ?", board));

            Page empty = staff.post("/rentals/" + board + "/edit",
                    form("itemId", String.valueOf(snowboard), "start", "", "end", ""));
            assertEquals(200, empty.status);
            shows(empty, "Введите дату и время начала");

            Page busy = staff.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(rollers),
                    "start", "2026-12-10T16:00", "end", "2026-12-10T18:00"));
            shows(busy, BUSY);

            Page wrongTerm = staff.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(snowboard),
                    "start", "2026-12-11T13:00", "end", "2026-12-11T12:00"));
            shows(wrongTerm, WRONG_TERM);

            Page same = staff.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(snowboard),
                    "start", "2026-12-11T12:00", "end", "2026-12-12T12:00"));
            assertEquals(302, same.status, same.text());
            Page after = staff.follow(same);
            assertNull(success(after), "не изменившиеся данные не сообщаются как сохраненные");
            assertEquals(start, database.scalar("SELECT start_time FROM rentals WHERE id = ?", board),
                    "после отправки неизменившихся данных срок брони тот же");

            Page prolonged = staff.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(snowboard),
                    "start", "2026-12-11T12:00", "end", "2026-12-12T14:00"));
            shows(staff.follow(prolonged), SAVED);
            assertEquals(Timestamp.valueOf(LocalDateTime.of(2026, 12, 12, 14, 0)),
                    database.scalar("SELECT planned_end FROM rentals WHERE id = ?", board), "меняется только окончание");
            assertEquals(start, database.scalar("SELECT start_time FROM rentals WHERE id = ?", board));
        }
    }

    /**
     * Единица брони ушла в ремонт: она остается в списке
     * выбора, чтобы бронь молча не переехала на другой инвентарь.
     */
    @Test
    @DisplayName("единица брони ушла в ремонт: она остается в списке выбора, чтобы бронь не переехала на другую единицу")
    void itemWentToRepair() {
        long board = rental("BOARD-003", "BOOKED");
        long snowboard = item("BOARD-003");
        database.update("UPDATE inventory_items SET status = 'IN_REPAIR' WHERE id = ?", snowboard);
        try (WebClient staff = entered(STAFF)) {
            Page page = staff.get("/rentals/" + board + "/edit");
            assertEquals(200, page.status, "страница изменения брони открывается, даже если единица больше не выдается");
            assertTrue(page.html.contains("value=\"" + snowboard + "\""),
                    "единица брони осталась в списке выбора, которого нет среди доступных");
            shows(page, "BOARD-003 — Сноуборд Jones (152)");
            shows(page, "сейчас не выдается");
        }
    }

    /** Выданную аренду отменить нельзя: открывается список аренд с текстом отказа. */
    @Test
    @DisplayName("выданную аренду отменить нельзя: открывается список аренд с текстом отказа")
    void deleteRefused() {
        long skate = rental("SKATE-002", "ACTIVE");
        try (WebClient staff = entered(STAFF)) {
            Page refused = staff.post("/rentals/" + skate + "/delete", Map.of());
            assertEquals(302, refused.status, refused.text());
            assertEquals(ONLY_BOOKING, error(staff.follow(refused)), "отказ показывается сообщением об ошибке");
            assertEquals("ACTIVE", database.scalar("SELECT status FROM rentals WHERE id = ?", skate));
            assertEquals(17, database.count("rentals"), "выданная аренда остается в базе");
        }
    }

    /**
     * Прием инвентаря: ошибки заполнения и отказы службы
     * ничего не начисляют, возврат в срок со штрафом за повреждение.
     */
    @Test
    @DisplayName("прием инвентаря: ошибки и отказы ничего не начисляют, возврат в срок со штрафом за повреждение")
    void returning() {
        long bike = rental("BIKE-002", "ACTIVE");
        long bicycle = item("BIKE-002");
        long board = rental("BOARD-003", "BOOKED");
        int payments = database.count("payments");
        String onTime = "2026-12-10T10:00";
        try (WebClient staff = entered(STAFF)) {
            Page noTime = staff.post("/rentals/" + bike + "/return",
                    form("condition", "GOOD", "status", "AVAILABLE", "damageFee", "0"));
            assertEquals(200, noTime.status);
            shows(noTime, "Введите дату и время возврата");

            Page damaged = staff.post("/rentals/" + bike + "/return",
                    form("actualEnd", onTime, "condition", "DAMAGED", "status", "AVAILABLE", "damageFee", "500"));
            shows(damaged, "Поврежденному инвентарю нужен статус «В ремонте» или «Списана»");

            Page future = staff.post("/rentals/" + bike + "/return",
                    form("actualEnd", "2026-12-10T12:00", "condition", "GOOD", "status", "AVAILABLE"));
            shows(future, "Время возврата не может быть в будущем");

            Page early = staff.post("/rentals/" + bike + "/return",
                    form("actualEnd", "2026-12-10T04:00", "condition", "GOOD", "status", "AVAILABLE"));
            shows(early, "Время возврата не может быть раньше выдачи");
            assertEquals("ACTIVE", database.scalar("SELECT status FROM rentals WHERE id = ?", bike),
                    "после отказов аренда остается выданной");
            assertEquals(payments, database.count("payments"), "отказы не начисляют платежей");

            Page notIssued = staff.post("/rentals/" + board + "/return",
                    form("actualEnd", onTime, "condition", "GOOD", "status", "AVAILABLE"));
            assertEquals(400, notIssued.status, notIssued.text());
            shows(notIssued, "Принять можно только выданный инвентарь");

            Page accepted = staff.post("/rentals/" + bike + "/return",
                    form("actualEnd", onTime, "condition", "DAMAGED", "status", "IN_REPAIR", "damageFee", "500"));
            assertEquals(302, accepted.status, accepted.text());
            Page list = staff.follow(accepted);
            assertEquals("Инвентарь принят, статус: В ремонте. Штраф за повреждение: 500,00 ₽.", success(list),
                    "возврат в срок сообщает только штраф за повреждение, без просрочки");
            assertEquals("RETURNED", database.scalar("SELECT status FROM rentals WHERE id = ?", bike));
            assertEquals(1L, database.scalar(
                    "SELECT count(*) FROM payments WHERE rental_id = ? AND kind = 'DAMAGE_FEE'", bike),
                    "штраф за повреждение сохраняется платежом");
            assertEquals(0L, database.scalar(
                    "SELECT count(*) FROM payments WHERE rental_id = ? AND kind = 'LATE_FEE'", bike),
                    "возврат в срок не начисляет просрочку");
            assertEquals("IN_REPAIR", database.scalar("SELECT status FROM inventory_items WHERE id = ?", bicycle));
            assertEquals("DAMAGED", database.scalar("SELECT condition FROM inventory_items WHERE id = ?", bicycle));
        }
    }

    /**
     * Выполняет запрос, возвращающий одно значение, и превращает его в число типа long.
     *
     * @param sql текст запроса с вопросами вместо значений
     * @param args значения для вопросов запроса, по порядку
     * @return значение первого столбца первой строки как число
     */
    private long id(String sql, Object... args) {
        return (long) database.scalar(sql, args);
    }

    /**
     * Находит единицу инвентаря по ее инвентарному номеру.
     *
     * @param inventoryNumber инвентарный номер единицы, например BOARD-003
     * @return номер единицы инвентаря
     */
    private long item(String inventoryNumber) {
        return id("SELECT id FROM inventory_items WHERE inventory_number = ?", inventoryNumber);
    }

    /**
     * Находит аренду или бронь единицы по ее инвентарному номеру и статусу.
     *
     * @param inventoryNumber инвентарный номер единицы, например BOARD-003
     * @param status статус аренды, например BOOKED
     * @return номер аренды
     */
    private long rental(String inventoryNumber, String status) {
        return id("SELECT r.id FROM rentals r JOIN inventory_items i ON i.id = r.item_id "
                + "WHERE i.inventory_number = ? AND r.status = ?", inventoryNumber, status);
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

}
