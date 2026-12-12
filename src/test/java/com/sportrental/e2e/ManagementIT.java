package com.sportrental.e2e;

import com.sportrental.testsupport.e2e.Page;
import com.sportrental.testsupport.e2e.WebClient;
import com.sportrental.testsupport.it.Database;
import com.sportrental.testsupport.it.EndToEndTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;

import static com.sportrental.testsupport.e2e.Forms.form;
import static com.sportrental.testsupport.e2e.Forms.param;
import static com.sportrental.testsupport.e2e.Forms.shows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Сквозные сценарии работы с приложением через настоящие HTTP-запросы на демонстрационной
 * базе: каталог и фото, тарифы, инвентарь с загрузкой фото, клиенты, пользователи, аренды
 * от оформления до возврата со штрафом, бронирование клиентом, регистрация и страницы ошибок.
 *
 * <p>Часы приложения остановлены на {@link Database#NOW} (10.12.2026 10:00), поэтому
 * сроки и суммы известны заранее.
 */
class ManagementIT extends EndToEndTestBase {

    private static final LocalDateTime NOW = Database.NOW;
    private static final String SAVED = "Изменения сохранены";
    private static final String NOTHING = "По вашему запросу ничего не найдено";

    /** Каталог открывается плитками и таблицей, поиск безрезультатен, фото отдается. */
    @Test
    @DisplayName("каталог открывается плитками и таблицей, поиск безрезультатен, фото отдается")
    void catalog() {
        try (WebClient client = entered(CLIENT)) {
            Page home = client.get("/");
            assertEquals(200, home.status);
            shows(home, "Вы вошли: client (клиент)");
            Page table = client.get("/inventory/view/table");
            assertEquals(302, table.status, table.text());
            assertTrue(table.location.startsWith("/inventory"), table.location);
            assertEquals(302, client.get("/inventory/view/tiles").status);
        }
        try (WebClient staff = entered(STAFF)) {
            Page found = staff.get("/inventory?search=Salomon&sort=inventoryNumber&dir=desc&count=5");
            assertEquals(200, found.status);
            shows(found, "Горные лыжи Salomon");
            shows(staff.get("/inventory?search=zzz"), NOTHING);
            shows(staff.get("/inventory?search=" + param("' OR '1'='1") + "&category=1&condition=GOOD"
                    + "&status=AVAILABLE"), NOTHING);
            long skis = id("SELECT id FROM inventory_items WHERE inventory_number = 'SKI-001'");
            Page photo = staff.get("/inventory/" + skis + "/photo");
            assertEquals(200, photo.status, "фото единицы отдается по HTTP");
            assertFalse(photo.text().contains("<html"), "в ответе изображение, а не страница");
        }
    }

    /** Сотрудник ведет тарифы: ошибки проверки, добавление, правка и удаление. */
    @Test
    @DisplayName("сотрудник ведет тарифы: ошибки проверки, добавление, правка и удаление")
    void tariffs() {
        try (WebClient staff = entered(STAFF)) {
            Page list = staff.get("/tariffs");
            assertEquals(200, list.status);
            shows(list, "Самокаты");

            Page empty = staff.post("/tariffs/new", form("name", "", "pricePerHour", "", "pricePerDay", ""));
            assertEquals(200, empty.status, "форма с ошибками показывается снова");
            shows(empty, "Введите название категории");
            shows(empty, "Введите цену за час");
            Page negative = staff.post("/tariffs/new",
                    form("name", "Ракетки", "pricePerHour", "-1", "pricePerDay", "10"));
            shows(negative, "Цена должна быть больше нуля");
            assertEquals(7, database.count("tariffs"), "ошибочная форма ничего не сохраняет");

            Page created = staff.post("/tariffs/new",
                    form("name", "Тюбинги", "pricePerHour", "100.50", "pricePerDay", "400"));
            assertEquals(302, created.status, created.text());
            shows(staff.follow(created), "Категория с тарифом добавлена");
            assertEquals(8, database.count("tariffs"));

            long id = id("SELECT t.id FROM tariffs t JOIN categories c ON c.id = t.category_id "
                    + "WHERE c.name = 'Тюбинги'");
            assertEquals(200, staff.get("/tariffs?edit=" + id).status);
            Page saved = staff.post("/tariffs/" + id + "/edit",
                    form("name", "Тюбинги", "pricePerHour", "120", "pricePerDay", "450"));
            shows(staff.follow(saved), SAVED);
            assertEquals(0, new BigDecimal("120.00").compareTo(
                    (BigDecimal) database.scalar("SELECT price_per_hour FROM tariffs WHERE id = ?", id)));

            Page deleted = staff.post("/tariffs/" + id + "/delete", Map.of());
            shows(staff.follow(deleted), "Категория с тарифом удалена");
            assertEquals(7, database.count("tariffs"));

            long skis = id("SELECT t.id FROM tariffs t JOIN categories c ON c.id = t.category_id "
                    + "WHERE c.name = 'Лыжи'");
            Page refused = staff.post("/tariffs/" + skis + "/delete", Map.of());
            assertFalse(staff.follow(refused).contains("Категория с тарифом удалена"),
                    "категория, у которой есть инвентарь, не удаляется");
            assertEquals(7, database.count("tariffs"));
        }
    }

    /** Сотрудник ведет инвентарь: проверка формы, фото, правка, удаление. */
    @Test
    @DisplayName("сотрудник ведет инвентарь: проверка формы, фото, правка, удаление")
    void inventory() {
        long skis = id("SELECT id FROM categories WHERE name = 'Лыжи'");
        Map<String, String> tube = form("inventoryNumber", "TUBE-001", "name", "Тюбинг надувной",
                "categoryId", String.valueOf(skis), "size", "M", "condition", "GOOD", "status", "AVAILABLE");
        try (WebClient staff = entered(STAFF)) {
            assertEquals(200, staff.get("/inventory/new").status);

            Page empty = staff.post("/inventory/new", form("inventoryNumber", "", "name", "",
                    "categoryId", "", "size", "", "condition", "GOOD", "status", "AVAILABLE"));
            assertEquals(200, empty.status);
            shows(empty, "Введите инвентарный номер");
            shows(empty, "Введите название");
            shows(empty, "Выберите категорию");

            Page created = staff.upload("/inventory/new", tube, "photo", "tube.png", png(), "image/png");
            assertEquals(302, created.status, created.text());
            shows(staff.follow(created), "Единица инвентаря добавлена");
            assertEquals(29, database.count("inventory_items"));
            long id = id("SELECT id FROM inventory_items WHERE inventory_number = 'TUBE-001'");
            assertEquals(29, database.count("item_photos"), "фото сохраняется в базе, а не на диске");
            assertEquals(200, staff.get("/inventory/" + id + "/photo").status);

            Page edit = staff.get("/inventory/" + id + "/edit");
            assertEquals(200, edit.status);
            tube.put("name", "Тюбинг надувной большой");
            shows(staff.follow(staff.post("/inventory/" + id + "/edit", tube)), SAVED);
            assertEquals("Тюбинг надувной большой", database.scalar(
                    "SELECT name FROM inventory_items WHERE id = ?", id));

            tube.put("removePhoto", "on");
            shows(staff.follow(staff.post("/inventory/" + id + "/edit", tube)), SAVED);
            assertEquals(28, database.count("item_photos"), "фото удаляется из формы");

            Page deleted = staff.post("/inventory/" + id + "/delete", Map.of());
            shows(staff.follow(deleted), "Единица инвентаря удалена");
            assertEquals(28, database.count("inventory_items"));

            long used = id("SELECT id FROM inventory_items WHERE inventory_number = 'SKI-001'");
            Page refused = staff.post("/inventory/" + used + "/delete", Map.of());
            assertFalse(staff.follow(refused).contains("Единица инвентаря удалена"),
                    "инвентарь, который указан в арендах, не удаляется");
            assertEquals(28, database.count("inventory_items"));
        }
    }

    /** Сотрудник ведет карточки клиентов, у карточки с записью при удалении закрывается и запись. */
    @Test
    @DisplayName("сотрудник ведет карточки клиентов, у карточки с записью при удалении закрывается и запись")
    void customers() {
        Map<String, String> nova = form("fullName", "Новикова Ольга Петровна",
                "phone", "+7 905 300-22-11", "email", "nova@example.ru");
        try (WebClient staff = entered(STAFF); WebClient admin = entered(ADMIN)) {
            Page list = staff.get("/customers?search=" + param("петров"));
            assertEquals(200, list.status);
            shows(list, "Петрова Анна Владимировна");
            assertEquals(200, staff.get("/customers/new").status);

            Page invalid = staff.post("/customers/new",
                    form("fullName", "", "phone", "abc", "email", "не почта"));
            shows(invalid, "Введите фамилию, имя и отчество");
            shows(invalid, "Телефон из цифр");
            shows(invalid, "Неверный адрес электронной почты");
            assertEquals(10, database.count("customers"));

            Page created = staff.post("/customers/new", nova);
            assertEquals(302, created.status, created.text());
            shows(staff.follow(created), "Клиент добавлен");
            assertEquals(11, database.count("customers"));

            long id = id("SELECT id FROM customers WHERE full_name = 'Новикова Ольга Петровна'");
            assertEquals(200, staff.get("/customers/" + id + "/edit").status);
            nova.put("phone", "+7 905 300-22-12");
            shows(staff.follow(staff.post("/customers/" + id + "/edit", nova)), SAVED);

            Page account = admin.post("/admin/users/new", form("login", "novikova", "password", "novikova123",
                    "roleName", "CLIENT", "customerId", String.valueOf(id), "fullName", ""));
            assertEquals(302, account.status, account.text());
            shows(admin.follow(account), "Пользователь создан");
            try (WebClient registered = visitor()) {
                assertEquals("/", registered.login("novikova", "novikova123").location,
                        "клиент, заведенный администратором, входит");
            }

            long maria = id("SELECT id FROM customers WHERE full_name = 'Кузнецова Мария Дмитриевна'");
            Page refused = staff.post("/customers/" + maria + "/delete", Map.of());
            shows(staff.follow(refused), "есть открытые аренды или брони");
            assertEquals(0L, deletedCustomers(), "клиент с открытыми арендами остается в базе");

            Page deleted = staff.post("/customers/" + id + "/delete", Map.of());
            shows(staff.follow(deleted), "Клиент удален");
            assertEquals(1L, deletedCustomers());
            assertEquals(Boolean.FALSE, database.scalar("SELECT enabled FROM users WHERE login = 'novikova'"),
                    "запись клиента, привязанного к удаленной карточке, закрывается");
            try (WebClient blocked = visitor()) {
                assertEquals("/login?blocked", blocked.login("novikova", "novikova123").location);
            }

            Page restored = staff.post("/customers/" + id + "/restore", Map.of());
            shows(staff.follow(restored), "Карточка клиента восстановлена");
            assertEquals(0L, deletedCustomers());
            assertEquals(Boolean.TRUE, database.scalar("SELECT enabled FROM users WHERE login = 'novikova'"));
            try (WebClient returned = visitor()) {
                assertEquals("/", returned.login("novikova", "novikova123").location);
            }
        }
    }

    /** Администратор ведет учетные записи: создание, правка, роль, блокировка, удаление. */
    @Test
    @DisplayName("администратор ведет учетные записи: создание, правка, роль, блокировка, удаление")
    void users() {
        try (WebClient admin = entered(ADMIN)) {
            Page list = admin.get("/admin/users?search=staff&enabled=true&sort=login&dir=asc&page=0");
            assertEquals(200, list.status);
            shows(list, "staff");
            assertEquals(200, admin.get("/admin/users/new").status);

            Page taken = admin.post("/admin/users/new", form("login", "client", "password", "secret-12",
                    "roleName", "STAFF", "fullName", "Новый Сотрудник"));
            assertEquals(200, taken.status, "форма с занятым логином показывается снова");
            assertEquals(3, database.count("users"));

            Page created = admin.post("/admin/users/new", form("login", "manager", "password", "secret-12",
                    "roleName", "STAFF", "fullName", "Менеджеров Пётр Ильич"));
            assertEquals(302, created.status, created.text());
            shows(admin.follow(created), "Пользователь создан");
            assertEquals(4, database.count("users"));
            assertEquals("STAFF", roleOf(id("SELECT id FROM users WHERE login = 'manager'")));
            try (WebClient manager = visitor()) {
                assertEquals("/", manager.login("manager", "secret-12").location,
                        "новый сотрудник входит с паролем из формы");
            }

            long id = id("SELECT id FROM users WHERE login = 'manager'");
            assertEquals(200, admin.get("/admin/users/" + id + "/edit").status);
            Page renamed = admin.post("/admin/users/" + id + "/edit", form("login", "manager", "password", "",
                    "roleName", "STAFF", "fullName", "Менеджеров Илья Ильич"));
            shows(admin.follow(renamed), SAVED);
            shows(admin.follow(admin.post("/admin/users/" + id + "/role?roleName=ADMIN", Map.of())), SAVED);
            assertEquals("ADMIN", roleOf(id));
            shows(admin.follow(admin.post("/admin/users/" + id + "/enabled?value=false", Map.of())), SAVED);
            assertEquals(Boolean.FALSE, database.scalar("SELECT enabled FROM users WHERE id = ?", id));
            try (WebClient blocked = visitor()) {
                assertEquals("/login?blocked", blocked.login("manager", "secret-12").location);
            }

            Page deleted = admin.post("/admin/users/" + id + "/delete", Map.of());
            shows(admin.follow(deleted), "Пользователь удален");
            assertEquals(3, database.count("users"));

            long own = id("SELECT id FROM users WHERE login = 'admin'");
            assertFalse(admin.follow(admin.post("/admin/users/" + own + "/delete", Map.of()))
                    .contains("Пользователь удален"), "свою учетную запись удалить нельзя");
            assertEquals(3, database.count("users"));
            assertFalse(admin.follow(admin.post("/admin/users/" + own + "/role?roleName=CLIENT", Map.of()))
                    .contains(SAVED), "свою роль администратору менять нельзя");
            assertEquals("ADMIN", roleOf(own));
        }
    }

    /** Сотрудник оформляет аренду, выдает бронь, принимает просроченную и правит брони. */
    @Test
    @DisplayName("сотрудник оформляет аренду, выдает бронь, принимает просроченную и правит брони")
    void rentals() {
        long ivanov = id("SELECT c.id FROM customers c JOIN users u ON u.customer_id = c.id "
                + "WHERE u.login = 'client'");
        long item = freeItem();
        long roll = id("SELECT r.id FROM rentals r JOIN inventory_items i ON i.id = r.item_id "
                + "WHERE i.inventory_number = 'ROLL-003'");
        long skate = id("SELECT r.id FROM rentals r JOIN inventory_items i ON i.id = r.item_id "
                + "WHERE i.inventory_number = 'SKATE-002' AND r.status = 'ACTIVE'");
        long board = id("SELECT r.id FROM rentals r JOIN inventory_items i ON i.id = r.item_id "
                + "WHERE i.inventory_number = 'BOARD-003'");
        long boardItem = id("SELECT id FROM inventory_items WHERE inventory_number = 'BOARD-003'");
        try (WebClient staff = entered(STAFF)) {
            Page active = staff.get("/rentals?status=ACTIVE&search=" + param("петров") + "&sort=start&dir=asc");
            assertEquals(200, active.status);
            shows(active, "Петрова Анна Владимировна");
            assertEquals(200, staff.get("/rentals?customer=" + ivanov).status);
            assertEquals(200, staff.get("/rentals/new").status);

            Page created = staff.post("/rentals", form("customerId", String.valueOf(ivanov),
                    "itemId", String.valueOf(item), "start", "2026-12-10T10:00", "end", "2026-12-10T12:00"));
            assertEquals(302, created.status, created.text());
            shows(staff.follow(created), "Инвентарь выдан, к оплате");
            BigDecimal hour = (BigDecimal) database.scalar("SELECT t.price_per_hour FROM tariffs t "
                    + "JOIN inventory_items i ON i.category_id = t.category_id WHERE i.id = ?", item);
            BigDecimal day = (BigDecimal) database.scalar("SELECT t.price_per_day FROM tariffs t "
                    + "JOIN inventory_items i ON i.category_id = t.category_id WHERE i.id = ?", item);
            long issuedNow = id("SELECT id FROM rentals WHERE item_id = ? AND start_time = ?", item, NOW);
            assertEquals("ACTIVE", database.scalar("SELECT status FROM rentals WHERE id = ?", issuedNow),
                    "аренда, начавшаяся сейчас, сразу выдана");
            assertEquals(0, hour.multiply(BigDecimal.valueOf(2)).min(day).compareTo(
                    (BigDecimal) database.scalar("SELECT total_cost FROM rentals WHERE id = ?", issuedNow)));
            assertEquals(1L, database.scalar(
                    "SELECT count(*) FROM payments WHERE rental_id = ? AND kind = 'RENT'", issuedNow));
            assertEquals(18, database.count("rentals"));
            assertEquals(18, database.count("payments"));

            Page issued = staff.post("/rentals/" + roll + "/issue", Map.of());
            assertEquals(302, issued.status, issued.text());
            shows(staff.follow(issued), "Инвентарь выдан, к оплате 700,00");
            assertEquals("ACTIVE", database.scalar("SELECT status FROM rentals WHERE id = ?", roll));
            assertEquals(1L, database.scalar(
                    "SELECT count(*) FROM payments WHERE rental_id = ? AND kind = 'RENT'", roll));
            assertEquals(19, database.count("payments"));
            Page again = staff.post("/rentals/" + roll + "/issue", Map.of());
            shows(staff.follow(again), "Инвентарь уже выдан, повторная выдача не нужна");
            assertEquals(19, database.count("payments"), "повторная выдача не создает платеж");

            assertEquals(200, staff.get("/rentals/" + skate + "/return").status);
            Page preview = staff.post("/rentals/" + skate + "/return", form("actualEnd", "2026-12-10T10:00",
                    "condition", "GOOD", "status", "AVAILABLE", "damageFee", "0", "preview", "1"));
            assertEquals(200, preview.status, "расчет штрафа показывается в форме");
            shows(preview, "1 800");  // 6 часов × 200 × 1.5
            assertEquals("ACTIVE", database.scalar("SELECT status FROM rentals WHERE id = ?", skate));
            Page returned = staff.post("/rentals/" + skate + "/return", form("actualEnd", "2026-12-10T10:00",
                    "condition", "GOOD", "status", "AVAILABLE", "damageFee", "0"));
            assertEquals(302, returned.status, returned.text());
            shows(staff.follow(returned), "Инвентарь принят, статус: Доступна");
            assertEquals("RETURNED", database.scalar("SELECT status FROM rentals WHERE id = ?", skate));
            assertEquals("AVAILABLE", database.scalar(
                    "SELECT status FROM inventory_items WHERE inventory_number = 'SKATE-002'"));
            assertEquals(1L, database.scalar(
                    "SELECT count(*) FROM payments WHERE rental_id = ? AND kind = 'LATE_FEE'", skate));
            assertEquals(20, database.count("payments"));

            assertEquals(200, staff.get("/rentals/" + board + "/edit").status);
            Page edited = staff.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(boardItem),
                    "start", "2026-12-11T13:00", "end", "2026-12-11T16:00"));
            shows(staff.follow(edited), SAVED);
            assertEquals(Timestamp.valueOf(LocalDateTime.of(2026, 12, 11, 13, 0)),
                    database.scalar("SELECT start_time FROM rentals WHERE id = ?", board));
            Page cancelled = staff.post("/rentals/" + board + "/delete", Map.of());
            shows(staff.follow(cancelled), "Бронь отменена");
            assertEquals(17, database.count("rentals"));
        }
    }

    /** Клиент бронирует свободную единицу и не может ни занять занятую, ни открыть чужое. */
    @Test
    @DisplayName("клиент бронирует свободную единицу и не может ни занять занятую, ни открыть чужое")
    void clientBooking() {
        long free = freeItem();
        long boardItem = id("SELECT id FROM inventory_items WHERE inventory_number = 'BOARD-003'");
        long board = id("SELECT r.id FROM rentals r WHERE r.item_id = ? AND r.status = 'BOOKED'", boardItem);
        long foreign = id("SELECT r.id FROM rentals r JOIN inventory_items i ON i.id = r.item_id "
                + "WHERE i.inventory_number = 'SKATE-002'");
        try (WebClient client = entered(CLIENT)) {
            Page mine = client.get("/rentals/my");
            assertEquals(200, mine.status);
            assertEquals(200, client.get("/rentals/my?status=RETURNED&search=" + param("лыж")
                    + "&sort=start&dir=asc").status);

            assertEquals(403, client.get("/rentals/new").status, "клиенту закрыта страница оформления");
            assertEquals(403, client.post("/tariffs/1/delete", Map.of()).status);
            assertEquals(403, client.post("/inventory/" + free + "/delete", Map.of()).status);
            assertEquals(403, client.get("/admin/users").status);
            assertEquals(403, client.get("/statistics").status);
            assertEquals(403, client.get("/rentals/" + foreign + "/edit").status, "чужая аренда закрыта");
            assertEquals(403, client.post("/rentals/" + foreign + "/delete", Map.of()).status);
            assertEquals(7, database.count("tariffs"));

            Page empty = client.post("/rentals/book", form("itemId", String.valueOf(free), "start", "", "end", ""));
            assertEquals(200, empty.status);
            shows(empty, "Введите дату и время начала");
            Page preview = client.post("/rentals/book", form("itemId", String.valueOf(free),
                    "start", "2026-12-10T16:00", "end", "2026-12-10T18:00", "preview", "1"));
            assertEquals(200, preview.status, "предварительный расчет не создает бронь");
            assertEquals(17, database.count("rentals"));

            Page booked = client.post("/rentals/book", form("itemId", String.valueOf(free),
                    "start", "2026-12-10T12:00", "end", "2026-12-10T14:00"));
            assertEquals(302, booked.status, booked.text());
            shows(client.follow(booked), "Бронь оформлена");
            assertEquals(1L, database.scalar("SELECT count(*) FROM rentals WHERE item_id = ? AND status = 'BOOKED'"
                    + " AND start_time = ?", free, NOW.plusHours(2)), "бронь клиента сохранена");

            Page busy = client.post("/rentals/book", form("itemId", String.valueOf(boardItem),
                    "start", "2026-12-11T13:00", "end", "2026-12-11T14:00"));
            Page busyPage = busy.status == 302 ? client.follow(busy) : busy;
            shows(busyPage, "уже занята на выбранный срок");
            assertEquals(18, database.count("rentals"), "занятый срок бронью не становится");

            Page edited = client.post("/rentals/" + board + "/edit", form("itemId", String.valueOf(boardItem),
                    "start", "2026-12-11T14:00", "end", "2026-12-11T17:00"));
            shows(client.follow(edited), SAVED);
            Page cancelled = client.post("/rentals/" + board + "/delete", Map.of());
            shows(client.follow(cancelled), "Бронь отменена");
            assertEquals(17, database.count("rentals"));
        }
    }

    /** Гость регистрируется: занятый логин и неверные поля отклоняются, пароль хранится хешем. */
    @Test
    @DisplayName("гость регистрируется: занятый логин и неверные поля отклоняются, пароль хранится хешем")
    void registration() {
        Map<String, String> fedorov = form("fullName", "Фёдоров Иван Петрович", "phone", "+7 903 111-22-33",
                "email", "", "login", "fedorov", "password", "fedorov123", "confirm", "fedorov123");
        try (WebClient guest = visitor()) {
            assertEquals(200, guest.get("/register").status);

            Page taken = guest.post("/register", form("fullName", "Фёдоров Иван Петрович",
                    "phone", "+7 903 111-22-33", "email", "", "login", "client",
                    "password", "client12345", "confirm", "client12345"));
            assertEquals(200, taken.status, "регистрация с занятым логином не проходит");
            assertEquals(3, database.count("users"));

            Page invalid = guest.post("/register", form("fullName", "Фёдоров Иван Петрович",
                    "phone", "abc", "email", "", "login", "bad login!", "password", "fedorov123",
                    "confirm", "fedorov123"));
            shows(invalid, "Телефон из цифр");
            shows(invalid, "Логин из латинских букв");
            assertEquals(3, database.count("users"));

            Page created = guest.post("/register", fedorov);
            assertEquals(302, created.status, created.text());
            assertFalse(String.valueOf(created.location).contains("/register"), "регистрация прошла");
            assertEquals(4, database.count("users"));
            assertEquals(11, database.count("customers"));
            assertEquals("CLIENT", roleOf(id("SELECT id FROM users WHERE login = 'fedorov'")));
            assertTrue(String.valueOf(database.scalar("SELECT left(password_hash, 3) FROM users "
                    + "WHERE login = 'fedorov'")).startsWith("$2"), "пароль хранится хешем BCrypt");
            try (WebClient again = visitor()) {
                assertEquals("/", again.login("fedorov", "fedorov123").location, "новый клиент входит");
            }
        }
    }

    /** Страницы об авторе, 403 и 404, статистика. */
    @Test
    @DisplayName("страницы об авторе, 403 и 404, статистика")
    void pagesAndErrors() {
        try (WebClient guest = visitor()) {
            Page about = guest.get("/about");
            assertEquals(200, about.status);
            shows(about, "Рубцов Богдан Денисович");
            Page forbidden = guest.get("/error/403");
            assertEquals(403, forbidden.status, "страница запрета отвечает кодом 403");
            shows(forbidden, "Доступ запрещен");
            assertEquals(302, guest.get("/statistics").status, "гость направляется на вход");
        }
        try (WebClient client = entered(CLIENT)) {
            Page missing = client.get("/no-such-page");
            assertEquals(404, missing.status, "несуществующий адрес дает 404");
            shows(missing, "Страница не найдена");
        }
        try (WebClient admin = entered(ADMIN)) {
            Page statistics = admin.get("/statistics");
            assertEquals(200, statistics.status);
            assertEquals(200, admin.get("/statistics?from=2026-11-10&to=2026-12-10").status);
            assertEquals(200, admin.get("/statistics?from=zzz").status, "испорченная дата не ломает страницу");
            shows(admin.get("/statistics?from=zzz"), "Даты периода не распознаны");
            shows(admin.get("/statistics?from=2026-12-11&to=2026-12-01"), "Начало периода было позже конца");
            assertEquals(200, admin.get("/admin/users?role=2&enabled=false&sort=zzz&dir=up").status,
                    "неизвестная сортировка заменяется разрешенной");
            assertEquals(200, admin.get("/rentals?sort=zzz&page=-1").status);
            assertEquals(200, admin.get("/inventory?sort=zzz&dir=sideways&page=abc").status);
        }
    }

    /**
     * Создает картинку PNG размером 8 на 8 пикселей для загрузки фото через форму.
     *
     * @return байты картинки PNG
     */
    private static byte[] png() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", bytes);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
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
     * Читает из базы имя роли учетной записи.
     *
     * @param user номер учетной записи
     * @return имя роли в базе, например STAFF
     */
    private String roleOf(long user) {
        return (String) database.scalar(
                "SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?", user);
    }

    /**
     * Считает карточки клиентов, помеченные удаленными.
     *
     * @return число удаленных карточек клиентов
     */
    private long deletedCustomers() {
        return id("SELECT count(*) FROM customers WHERE deleted");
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
