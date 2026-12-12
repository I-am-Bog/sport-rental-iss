package com.sportrental.e2e;

import com.sportrental.testsupport.e2e.Page;
import com.sportrental.testsupport.e2e.WebClient;
import com.sportrental.testsupport.it.EndToEndTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.sportrental.testsupport.e2e.Forms.error;
import static com.sportrental.testsupport.e2e.Forms.form;
import static com.sportrental.testsupport.e2e.Forms.lacks;
import static com.sportrental.testsupport.e2e.Forms.shows;
import static com.sportrental.testsupport.e2e.Forms.success;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Формы управления в нештатных ситуациях через настоящие HTTP-запросы на демонстрационной базе:
 * ошибки полей и отказы правил в формах учетных записей, инвентаря, тарифов, клиентов, регистрации
 * и входа, сохранение без изменений, повторная загрузка фото по ETag и нечитаемые даты периода
 * статистики.
 *
 * <p>Ошибочные формы проверяются по сообщениям под полями и по тому, что база не изменилась,
 * а неизменившиеся данные — по отсутствию сообщения «Изменения сохранены» после перенаправления.
 */
class ManagementFormsIT extends EndToEndTestBase {

    /** Сообщение после любого изменения данных: одно и то же на всех страницах системы. */
    private static final String SAVED = "Изменения сохранены";

    /**
     * Учетные записи: ошибки полей, запрет собственных роли и блокировки, новый пароль и сохранение без изменений.
     */
    @Test
    @DisplayName("учетные записи: ошибки полей, запрет собственных роли и блокировки, новый пароль и сохранение без изменений")
    void userForms() {
        long client = id("SELECT id FROM users WHERE login = ?", CLIENT);
        long own = id("SELECT id FROM users WHERE login = ?", ADMIN);
        String adminName = (String) database.scalar("SELECT full_name FROM users WHERE login = ?", ADMIN);
        Map<String, String> manager = userForm("manager", "secret-12", "STAFF", "", "Менеджеров Петр Ильич");
        try (WebClient admin = entered(ADMIN)) {
            assertEquals(200, admin.get("/admin/users/" + client + "/edit").status, "форма учетной записи клиента открывается");
            Page ownPage = admin.get("/admin/users/" + own + "/edit");
            assertEquals(200, ownPage.status, "форма собственной записи администратора открывается");
            assertEquals(1, times(ownPage.text(), "Свою роль администратору менять нельзя"),
                    "под собственной записью выводится подсказка о запрете смены роли");

            Page badLogin = admin.post("/admin/users/new", changed(manager, "login", "ab"));
            assertEquals(200, badLogin.status, "форма с ошибкой открывается снова");
            shows(badLogin, "Логин: от 3 до 50 символов");
            shows(admin.post("/admin/users/new", changed(manager, "password", "")),
                    "Пароль должен быть не короче 8 символов");
            shows(admin.post("/admin/users/new", changed(manager, "password", "abc")),
                    "Пароль должен быть не короче 8 символов");
            shows(admin.post("/admin/users/new", changed(manager, "password", "я".repeat(40))),
                    "Пароль не должен быть длиннее 72 байт");
            shows(admin.post("/admin/users/new", changed(manager, "fullName", "")),
                    "Введите ФИО сотрудника или администратора");
            Page noCard = admin.post("/admin/users/new", changed(manager, "roleName", "CLIENT"));
            assertEquals(2, times(noCard.text(), "Выберите карточку клиента"),
                    "к варианту «Выберите карточку клиента» добавляется сообщение об ошибке");
            assertEquals(3, database.count("users"), "ошибочные формы ничего не создают");

            assertEquals("Пользователь создан", saved(admin, "/admin/users/new", manager));
            long staffUser = id("SELECT id FROM users WHERE login = 'manager'");
            String edit = "/admin/users/" + staffUser + "/edit";

            Page invalid = admin.post(edit, changed(manager, "login", "ab"));
            assertEquals(200, invalid.status, "форма изменения с ошибкой открывается снова");
            shows(invalid, "Логин: от 3 до 50 символов");
            shows(admin.post(edit, changed(manager, "fullName", "")), "Введите ФИО сотрудника или администратора");
            shows(admin.post(edit, changed(manager, "password", "abc")), "Пароль должен быть не короче 8 символов");
            Page noCardEdit = admin.post(edit, changed(manager, "roleName", "CLIENT"));
            assertEquals(2, times(noCardEdit.text(), "Выберите карточку клиента"),
                    "клиенту без карточки отказывает и форма изменения");
            assertEquals("STAFF", roleOf(staffUser), "ошибочные формы ничего не меняют");

            Page ownRole = admin.post("/admin/users/" + own + "/edit",
                    changed(manager, "login", ADMIN, "roleName", "STAFF", "fullName", adminName));
            assertEquals(200, ownRole.status);
            assertEquals(2, times(ownRole.text(), "Свою роль администратору менять нельзя"),
                    "к подсказке под ролью добавляется сообщение об отказе");
            assertEquals("ADMIN", roleOf(own), "роль собственной записи не меняется");

            assertNull(saved(admin, edit, changed(manager, "password", "")),
                    "если данные не изменились и поле пароля оставлено пустым, сообщение о сохранении не выводится");
            assertNull(saved(admin, "/admin/users/" + staffUser + "/role?roleName=STAFF", Map.of()),
                    "повторная установка той же роли не считается изменением");
            assertEquals(SAVED, saved(admin, "/admin/users/" + staffUser + "/role?roleName=ADMIN", Map.of()),
                    "смена роли сохраняется");
            assertEquals("ADMIN", roleOf(staffUser));

            assertEquals("Нельзя заблокировать собственную учетную запись",
                    refused(admin, "/admin/users/" + own + "/enabled?value=false", Map.of()));
            assertEquals(Boolean.TRUE, database.scalar("SELECT enabled FROM users WHERE id = ?", own),
                    "собственная запись остается активной");

            assertEquals(SAVED, saved(admin, edit, changed(manager, "password", "another-12")),
                    "новый пароль — тоже изменение данных");
        }
        try (WebClient newcomer = visitor()) {
            assertEquals("/", newcomer.login("manager", "another-12").location, "вход проходит уже с новым паролем");
        }
        try (WebClient outdated = visitor()) {
            assertEquals("/login?error", outdated.login("manager", "secret-12").location,
                    "прежний пароль больше не действует");
        }
    }

    /** Инвентарь: занятый номер, ошибки формы, сохранение без изменений, правка отдельных полей и фото по ETag. */
    @Test
    @DisplayName("инвентарь: занятый номер, ошибки формы, сохранение без изменений, правка отдельных полей и фото по ETag")
    void inventoryForms() {
        long skis = item("SKI-001");
        long skisCategory = id("SELECT id FROM categories WHERE name = 'Лыжи'");
        long boards = id("SELECT id FROM categories WHERE name = 'Сноуборды'");
        Map<String, String> tube = itemForm("TUBE-001", "Тюбинг надувной", skisCategory, "M", "GOOD", "AVAILABLE");
        try (WebClient staff = entered(STAFF)) {
            Page duplicate = staff.post("/inventory/new",
                    itemForm("ski-001", "Повтор лыж", skisCategory, "170", "GOOD", "AVAILABLE"));
            assertEquals(200, duplicate.status, "форма с ошибкой открывается снова");
            shows(duplicate, "Инвентарный номер «ski-001» уже занят");

            assertEquals("Единица инвентаря добавлена", saved(staff, "/inventory/new", tube));
            long tubeId = item("TUBE-001");
            String edit = "/inventory/" + tubeId + "/edit";

            Page editPage = staff.get(edit);
            assertEquals(200, editPage.status, "форма единицы без фото открывается");
            shows(editPage, "Нет фото");
            assertFalse(editPage.html.contains("Удалить текущее фото"), "если фото нет, удалять нечего");
            assertEquals(404, staff.get("/inventory/" + tubeId + "/photo").status, "единице без фото отвечает 404");

            Page noName = staff.post(edit, changed(tube, "name", ""));
            assertEquals(200, noName.status);
            shows(noName, "Введите название");
            shows(staff.post(edit, changed(tube, "inventoryNumber", "SKI-001")),
                    "Инвентарный номер «SKI-001» уже занят");

            assertNull(saved(staff, edit, tube),
                    "если не изменились ни данные, ни фото, сообщение о сохранении не выводится");

            Map<String, String> single = new LinkedHashMap<>();
            single.put("name", "Тюбинг надувной большой");
            single.put("size", "L");
            single.put("categoryId", String.valueOf(boards));
            single.put("condition", "WORN");
            single.put("status", "IN_REPAIR");
            single.put("inventoryNumber", "TUBE-002");
            for (Map.Entry<String, String> field : single.entrySet()) {
                tube = changed(tube, field.getKey(), field.getValue());
                assertEquals(SAVED, saved(staff, edit, tube),
                        "изменения одного поля " + field.getKey() + " достаточно для сообщения");
            }
            assertEquals("Тюбинг надувной большой", value(tubeId, "name"));
            assertEquals("L", value(tubeId, "size"));
            assertEquals(boards, value(tubeId, "category_id"));
            assertEquals("WORN", value(tubeId, "condition"));
            assertEquals("IN_REPAIR", value(tubeId, "status"));
            assertEquals("TUBE-002", value(tubeId, "inventory_number"));

            Page photo = staff.get("/inventory/" + skis + "/photo");
            assertEquals(200, photo.status, "демонстрационное фото отдается");
            String etag = photo.header("ETag");
            assertNotNull(etag, "фото сопровождается заголовком ETag");
            Page cached = staff.getWithHeader("/inventory/" + skis + "/photo", "If-None-Match", etag);
            assertEquals(304, cached.status, "при совпадении ETag фото передавать не нужно");
            assertTrue(cached.html.isEmpty(), "ответ 304 идет без тела");
        }
    }

    /** Категории и тарифы: повторяющееся название, сохранение без изменений, изменение отдельных цен. */
    @Test
    @DisplayName("категории и тарифы: повторяющееся название, сохранение без изменений, изменение отдельных цен")
    void tariffForms() {
        long skis = id("SELECT id FROM categories WHERE name = 'Лыжи'");
        Map<String, String> ski = form("name", "Лыжи", "pricePerHour", price(skis, "price_per_hour"),
                "pricePerDay", price(skis, "price_per_day"));
        String edit = "/tariffs/" + skis + "/edit";
        try (WebClient staff = entered(STAFF)) {
            Page duplicate = staff.post("/tariffs/new", ski);
            assertEquals(200, duplicate.status, "форма с ошибкой открывается снова");
            shows(duplicate, "Категория «Лыжи» уже существует");
            assertEquals(7, database.count("tariffs"), "повторяющаяся категория не создается");

            assertNull(saved(staff, edit, ski), "если название и цены не изменились, сообщение не выводится");
            assertEquals(SAVED, saved(staff, edit, changed(ski, "pricePerHour", "310")), "изменение цены за час");
            assertPrice("310", database.scalar("SELECT price_per_hour FROM tariffs WHERE category_id = ?", skis));
            assertEquals(SAVED, saved(staff, edit, changed(ski, "pricePerDay", "1250")), "изменение цены за сутки");
            assertPrice("1250", database.scalar("SELECT price_per_day FROM tariffs WHERE category_id = ?", skis));
        }
    }

    /**
     * Клиенты: ошибки формы, сохранение без изменений, изменение одной почты, удаление карточки без учетной записи.
     */
    @Test
    @DisplayName("клиенты: ошибки формы, сохранение без изменений, изменение одной почты, удаление карточки без учетной записи")
    void customerForms() {
        Map<String, String> nova = form("fullName", "Новикова Ольга Петровна", "phone", "+7 905 300-22-11",
                "email", "nova@example.ru");
        try (WebClient staff = entered(STAFF)) {
            assertEquals("Клиент добавлен", saved(staff, "/customers/new", nova));
            long novaId = id("SELECT id FROM customers WHERE full_name = 'Новикова Ольга Петровна'");
            String edit = "/customers/" + novaId + "/edit";

            Page invalid = staff.post(edit, form("fullName", "", "phone", "abc", "email", "не почта"));
            assertEquals(200, invalid.status, "форма с ошибками открывается снова");
            shows(invalid, "Введите фамилию, имя и отчество");
            shows(invalid, "Телефон из цифр");
            shows(invalid, "Неверный адрес электронной почты");
            assertTrue(invalid.html.contains("action=\"/customers/" + novaId + "/edit\""),
                    "форма с ошибками отправляется на адрес того же клиента");

            assertNull(saved(staff, edit, nova), "если данные клиента не изменились, сообщение не выводится");
            assertEquals(SAVED, saved(staff, edit, changed(nova, "email", "nova2@example.ru")),
                    "изменения одной почты достаточно для сообщения");
            assertEquals("nova2@example.ru", database.scalar("SELECT email FROM customers WHERE id = ?", novaId));

            assertEquals("Клиент удален, его завершенные аренды сохранены в истории",
                    saved(staff, "/customers/" + novaId + "/delete", Map.of()),
                    "у карточки без учетной записи сообщение не упоминает учетную запись");
            assertEquals(Boolean.TRUE, database.scalar("SELECT deleted FROM customers WHERE id = ?", novaId),
                    "карточка помечена удаленной");
        }
    }

    /**
     * Регистрация: несовпадение паролей, пароль длиннее 72 байт и пустые поля; вошедший не видит страницы входа и
     * регистрации.
     */
    @Test
    @DisplayName("регистрация: несовпадение паролей, пароль длиннее 72 байт и пустые поля; вошедший не видит страницы входа и регистрации")
    void registrationForms() {
        Map<String, String> fields = form("fullName", "Фёдоров Иван Петрович", "phone", "+7 903 111-22-33", "email", "",
                "login", "fedorov", "password", "fedorov123", "confirm", "fedorov456");
        try (WebClient guest = visitor()) {
            Page mismatch = guest.post("/register", fields);
            assertEquals(200, mismatch.status, "форма регистрации открывается снова");
            shows(mismatch, "Пароли не совпадают");

            String heavy = "я".repeat(40);
            shows(guest.post("/register", changed(fields, "password", heavy, "confirm", heavy)),
                    "Пароль длиннее 72 байт: сократите его");

            Page blank = guest.post("/register", changed(fields, "fullName", "", "phone", "",
                    "login", "", "password", "", "confirm", "novel-12"));
            assertEquals(200, blank.status);
            shows(blank, "Введите фамилию, имя и отчество");
            shows(blank, "Введите телефон");
            shows(blank, "Придумайте логин");
            shows(blank, "Придумайте пароль");
            lacks(blank, "Пароли не совпадают");
            lacks(blank, "Этот логин уже занят");
            lacks(blank, "72 байт");
            assertEquals(3, database.count("users"), "ошибочные формы ничего не создают");
            assertEquals(10, database.count("customers"), "карточка клиента тоже не создается");
        }
        try (WebClient client = entered(CLIENT)) {
            Page register = client.get("/register");
            assertEquals(302, register.status, "вошедший пользователь не видит страницу регистрации");
            assertEquals("/", register.location);
            Page login = client.get("/login");
            assertEquals(302, login.status, "вошедший пользователь не видит страницу входа");
            assertEquals("/", login.location);
        }
    }

    /** Страница входа: испорченное число минут не выводится, пустые логин и пароль дают отказ, а не аварию. */
    @Test
    @DisplayName("страница входа: испорченное число минут не выводится, пустые логин и пароль дают отказ, а не аварию")
    void loginForms() {
        try (WebClient guest = visitor()) {
            shows(guest.get("/login?attempts=5"), "мин.");
            Page broken = guest.get("/login?attempts=abc");
            assertEquals(200, broken.status, "страница входа открывается и с испорченным параметром");
            lacks(broken, "мин.");

            assertEquals("/login?error", guest.login("", "whatever-1").location,
                    "пустой логин дает тот же отказ, что и неверный пароль");
            assertEquals("/login?error", guest.post("/login", form("username", ADMIN)).location,
                    "форма без пароля дает отказ, а не аварию");
        }
    }

    /**
     * Статистика: нечитаемые даты заменяются последними 30 днями, а пустые поля открывают тот же период без
     * предупреждения.
     */
    @Test
    @DisplayName("статистика: нечитаемые даты заменяются последними 30 днями, а пустые поля открывают тот же период без предупреждения")
    void statisticsDates() {
        String notice = "Даты периода не распознаны, показаны последние 30 дней.";
        try (WebClient admin = entered(ADMIN)) {
            shows(admin.get("/statistics?from=2026-11-10&to=zzz"), notice);
            shows(admin.get("/statistics?from=zzz&to=2026-12-10"), notice);
            shows(admin.get("/statistics?to=zzz"), notice);
            Page blankDates = admin.get("/statistics?from=&to=");
            assertEquals(200, blankDates.status, "пустые даты открывают период по умолчанию");
            lacks(blankDates, "Даты периода не распознаны");
        }
        try (WebClient staff = entered(STAFF)) {
            Page blankFilters = staff.get("/customers?search=&sort=&dir=");
            assertEquals(200, blankFilters.status, "пустые параметры поиска и сортировки равносильны отсутствующим");
            assertFalse(blankFilters.html.contains("search="), "пустой поиск не попадает в ссылки таблицы");
        }
    }

    /**
     * Отправляет форму и проходит по перенаправлению вслед за ней. Так проверяется и отсутствие
     * сообщения, когда данные не изменились.
     *
     * @param browser посетитель, отправляющий форму
     * @param path адрес, на который отправляется форма, вместе с параметрами
     * @param fields поля формы с их значениями
     * @return текст сообщения об успешном действии или null, если сообщения нет
     */
    private String saved(WebClient browser, String path, Map<String, String> fields) {
        Page answer = browser.post(path, fields);
        assertEquals(302, answer.status, answer.text());
        return success(browser.follow(answer));
    }

    /**
     * Отправляет форму, на которую правило системы должно ответить отказом, и проходит по перенаправлению.
     *
     * @param browser посетитель, отправляющий форму
     * @param path адрес, на который отправляется форма, вместе с параметрами
     * @param fields поля формы с их значениями
     * @return текст сообщения об отказе или null, если сообщения нет
     */
    private String refused(WebClient browser, String path, Map<String, String> fields) {
        Page answer = browser.post(path, fields);
        assertEquals(302, answer.status, answer.text());
        return error(browser.follow(answer));
    }

    /**
     * Собирает поля формы учетной записи. Карточку клиента задают только роли «Клиент», ФИО — сотруднику
     * и администратору.
     *
     * @param login логин учетной записи
     * @param password пароль; пустая строка при создании недопустима
     * @param role название роли латиницей
     * @param customerId идентификатор карточки клиента или пустая строка, если карточка не выбрана
     * @param fullName ФИО сотрудника или администратора
     * @return карта полей формы
     */
    private static Map<String, String> userForm(String login, String password, String role, String customerId,
                                                String fullName) {
        return form("login", login, "password", password, "roleName", role, "customerId", customerId,
                "fullName", fullName);
    }

    /**
     * Собирает поля формы единицы инвентаря.
     *
     * @param number инвентарный номер единицы
     * @param name название единицы
     * @param category идентификатор категории
     * @param size размер единицы
     * @param condition состояние латиницей
     * @param status статус латиницей
     * @return карта полей формы
     */
    private static Map<String, String> itemForm(String number, String name, long category, String size,
                                                String condition, String status) {
        return form("inventoryNumber", number, "name", name, "categoryId", String.valueOf(category),
                "size", size, "condition", condition, "status", status);
    }

    /**
     * Копия формы, в которой несколько полей заменены заданными значениями. Исходная карта не меняется.
     *
     * @param fields поля исходной формы
     * @param pairs новые значения: имя поля, значение, имя поля, значение
     * @return карта полей с замененными значениями
     */
    private static Map<String, String> changed(Map<String, String> fields, Object... pairs) {
        Map<String, String> copy = new LinkedHashMap<>(fields);
        for (int i = 0; i < pairs.length; i += 2) {
            copy.put((String) pairs[i], (String) pairs[i + 1]);
        }
        return copy;
    }

    /**
     * Считает, сколько раз фраза встречается в тексте: так отличают сообщение об ошибке от такой же
     * по тексту подсказки или варианта выбора.
     *
     * @param text текст, в котором считается число вхождений
     * @param phrase фраза без знаков регулярных выражений
     * @return число вхождений фразы в текст
     */
    private static int times(String text, String phrase) {
        return text.split(phrase, -1).length - 1;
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
     * Находит единицу инвентаря по инвентарному номеру.
     *
     * @param inventoryNumber инвентарный номер единицы, например SKI-001
     * @return номер единицы инвентаря
     */
    private long item(String inventoryNumber) {
        return id("SELECT id FROM inventory_items WHERE inventory_number = ?", inventoryNumber);
    }

    /**
     * Читает из базы текстовое значение столбца единицы инвентаря.
     *
     * @param item номер единицы инвентаря
     * @param column имя столбца таблицы inventory_items
     * @return значение столбца в типе JDBC
     */
    private Object value(long item, String column) {
        return database.scalar("SELECT " + column + " FROM inventory_items WHERE id = ?", item);
    }

    /**
     * Читает из базы имя роли учетной записи.
     *
     * @param user номер учетной записи
     * @return имя роли, например STAFF
     */
    private String roleOf(long user) {
        return (String) database.scalar(
                "SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?", user);
    }

    /**
     * Читает цену тарифа категории так, как она записана в базе, чтобы отправить форму с прежним значением.
     *
     * @param category номер категории
     * @param column имя столбца таблицы tariffs: price_per_hour или price_per_day
     * @return цена в виде строки, например 300.00
     */
    private String price(long category, String column) {
        return String.valueOf(database.scalar("SELECT " + column + " FROM tariffs WHERE category_id = ?", category));
    }

    /**
     * Проверяет цену, не обращая внимания на число знаков после запятой: 310 и 310.00 — одна цена.
     *
     * @param expected ожидаемая цена в виде строки
     * @param actual значение из базы
     */
    private static void assertPrice(String expected, Object actual) {
        assertTrue(new BigDecimal(expected).compareTo((BigDecimal) actual) == 0,
                "ожидалась цена " + expected + ", получена " + actual);
    }

}
