package com.sportrental.database;

import com.sportrental.testsupport.it.IntegrationTestBase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка ограничений базы данных на настоящей PostgreSQL: даже если ошибка закралась бы
 * в код приложения, база не сохранит тариф с отрицательной ценой, аренду с перепутанными
 * сроками, второй логин, совпадающий без учета регистра, и тому подобное.
 * Тесты обращаются к базе напрямую, без контекста приложения.
 */
class SchemaIT extends IntegrationTestBase {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 10, 10, 0);
    private static final String HASH = "bcrypt-hash-placeholder-55-characters-long-xx-xxxx";
    private static final String RENTAL = "INSERT INTO rentals "
            + "(customer_id, item_id, start_time, planned_end, status, total_cost) ";
    private static final String RENTAL_WITH_RETURN = "INSERT INTO rentals "
            + "(customer_id, item_id, start_time, planned_end, actual_end, status, total_cost) ";
    private static final String TARIFF = "INSERT INTO tariffs "
            + "(category_id, price_per_hour, price_per_day) VALUES (?, ?, ?)";

    /** Создает таблицы, ограничения и индексы скриптом schema.sql перед всеми тестами класса. */
    @BeforeAll
    static void createSchema() {
        database.schema();
    }

    /** Очищает все таблицы перед каждым тестом, поэтому каждый тест заполняет пустую базу заново. */
    @BeforeEach
    void cleanTables() {
        database.wipe();
    }

    /** Тариф с отрицательной ценой часа не сохраняется. */
    @Test
    @DisplayName("тариф с отрицательной ценой часа не сохраняется")
    void negativeHourPrice() {
        long category = category("Лыжи");
        assertConstraint("tariffs_price_hour_chk", TARIFF,
                category, new BigDecimal("-1.00"), new BigDecimal("100.00"));
    }

    /** Тариф с нулевой ценой суток не сохраняется. */
    @Test
    @DisplayName("тариф с нулевой ценой суток не сохраняется")
    void zeroDayPrice() {
        long category = category("Лыжи");
        assertConstraint("tariffs_price_day_chk", TARIFF,
                category, new BigDecimal("100.00"), BigDecimal.ZERO);
    }

    /** У категории не может быть двух тарифов. */
    @Test
    @DisplayName("у категории не может быть двух тарифов")
    void oneTariffPerCategory() {
        long category = category("Лыжи");
        database.update(TARIFF, category, new BigDecimal("100.00"), new BigDecimal("1000.00"));
        assertConstraint("tariffs_category_id_key", TARIFF,
                category, new BigDecimal("200.00"), new BigDecimal("2000.00"));
    }

    /** Аренда, у которой окончание не позже начала, не сохраняется. */
    @Test
    @DisplayName("аренда, у которой окончание не позже начала, не сохраняется")
    void rentalPeriod() {
        long[] ids = customerAndItem();
        assertConstraint("rentals_period_chk", RENTAL + "VALUES (?, ?, ?, ?, 'BOOKED', 100.00)",
                ids[0], ids[1], START.plusHours(2), START.plusHours(2));
    }

    /** Аренда с отрицательной стоимостью не сохраняется. */
    @Test
    @DisplayName("аренда с отрицательной стоимостью не сохраняется")
    void rentalCost() {
        long[] ids = customerAndItem();
        assertConstraint("rentals_cost_chk", RENTAL + "VALUES (?, ?, ?, ?, 'BOOKED', -1.00)",
                ids[0], ids[1], START, START.plusHours(2));
    }

    /** Возврат не может быть записан раньше выдачи. */
    @Test
    @DisplayName("возврат не может быть записан раньше выдачи")
    void actualEndBeforeStart() {
        long[] ids = customerAndItem();
        assertConstraint("rentals_actual_end_chk", RENTAL_WITH_RETURN + "VALUES (?, ?, ?, ?, ?, 'RETURNED', 100.00)",
                ids[0], ids[1], START.plusHours(1), START.plusHours(3), START);
    }

    /** Возвращенная аренда обязана иметь время возврата. */
    @Test
    @DisplayName("возвращенная аренда обязана иметь время возврата")
    void returnedNeedsActualEnd() {
        long[] ids = customerAndItem();
        assertConstraint("rentals_status_chk",
                RENTAL_WITH_RETURN + "VALUES (?, ?, ?, ?, NULL, 'RETURNED', 100.00)",
                ids[0], ids[1], START, START.plusHours(2));
    }

    /** Невозвращенная аренда не может иметь время возврата. */
    @Test
    @DisplayName("невозвращенная аренда не может иметь время возврата")
    void openRentalWithoutActualEnd() {
        long[] ids = customerAndItem();
        assertConstraint("rentals_status_chk", RENTAL_WITH_RETURN + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', 100.00)",
                ids[0], ids[1], START, START.plusHours(2), START.plusHours(1));
    }

    /** Платеж с нулевой или отрицательной суммой не сохраняется. */
    @Test
    @DisplayName("платеж с нулевой или отрицательной суммой не сохраняется")
    void paymentAmount() {
        long[] ids = customerAndItem();
        long rental = (long) database.scalar(
                RENTAL + "VALUES (?, ?, ?, ?, 'ACTIVE', 100.00) RETURNING id",
                ids[0], ids[1], START, START.plusHours(2));
        assertConstraint("payments_amount_chk",
                "INSERT INTO payments (rental_id, amount, kind, paid_at) VALUES (?, ?, 'RENT', ?)",
                rental, BigDecimal.ZERO, START);
    }

    /** Логин уникален без учета регистра. */
    @Test
    @DisplayName("логин уникален без учета регистра")
    void loginCaseInsensitive() {
        long role = role("CLIENT");
        database.update("INSERT INTO users (login, password_hash, role_id) VALUES (?, '" + HASH + "', ?)",
                "Admin", role);
        assertConstraint("idx_users_login_lower",
                "INSERT INTO users (login, password_hash, role_id) VALUES (?, '" + HASH + "', ?)",
                "admin", role);
    }

    /** Инвентарный номер уникален. */
    @Test
    @DisplayName("инвентарный номер уникален")
    void inventoryNumberUnique() {
        long category = category("Лыжи");
        item(category, "SKI-001");
        assertConstraint("inventory_items_inventory_number_key",
                "INSERT INTO inventory_items (inventory_number, name, category_id, size, condition, status) "
                        + "VALUES (?, 'Лыжи', ?, '170', 'NEW', 'AVAILABLE')",
                "SKI-001", category);
    }

    /** Роль, на которую ссылается учетная запись, не удаляется. */
    @Test
    @DisplayName("роль, на которую ссылается учетная запись, не удаляется")
    void roleInUse() {
        long role = role("CLIENT");
        database.update("INSERT INTO users (login, password_hash, role_id) VALUES ('client', ?, ?)", HASH, role);
        assertConstraint("users_role_id_fkey", "DELETE FROM roles WHERE id = ?", role);
    }

    /** Фотография удаляется вместе с единицей инвентаря. */
    @Test
    @DisplayName("фотография удаляется вместе с единицей инвентаря")
    void photoRemovedWithItem() {
        long item = item(category("Лыжи"), "SKI-001");
        database.update("INSERT INTO item_photos (item_id, data, content_type) VALUES (?, ?, 'image/jpeg')",
                item, new byte[]{1, 2, 3});
        database.update("DELETE FROM inventory_items WHERE id = ?", item);
        assertEquals(0, database.count("item_photos"));
    }

    /** Скрипт схемы можно выполнять повторно. */
    @Test
    @DisplayName("скрипт схемы можно выполнять повторно")
    void schemaIsRepeatable() {
        database.schema();
        database.schema();
        assertEquals(9L, database.scalar("SELECT count(*) FROM information_schema.tables "
                + "WHERE table_schema = current_schema()"));
    }

    /**
     * Клиент и единица инвентаря, между которыми можно записать аренду.
     *
     * @return массив из двух чисел: номер клиента и номер единицы инвентаря
     */
    private long[] customerAndItem() {
        long customer = (long) database.scalar("INSERT INTO customers (full_name, phone) "
                + "VALUES ('Иванов Пётр Сергеевич', '+7 900 000-00-01') RETURNING id");
        return new long[]{customer, item(category("Лыжи"), "SKI-001")};
    }

    /**
     * Добавляет роль в базу и возвращает ее номер.
     *
     * @param name имя роли
     * @return номер новой роли
     */
    private long role(String name) {
        return (long) database.scalar("INSERT INTO roles (name) VALUES (?) RETURNING id", name);
    }

    /**
     * Добавляет категорию в базу и возвращает ее номер.
     *
     * @param name название категории
     * @return номер новой категории
     */
    private long category(String name) {
        return (long) database.scalar("INSERT INTO categories (name) VALUES (?) RETURNING id", name);
    }

    /**
     * Добавляет в базу единицу инвентаря с названием «Лыжи», размером 170, состоянием «Новое» и статусом «Доступна»,
     * затем возвращает ее номер.
     *
     * @param category номер категории, к которой относится единица
     * @param number инвентарный номер единицы
     * @return номер новой единицы инвентаря
     */
    private long item(long category, String number) {
        return (long) database.scalar("INSERT INTO inventory_items "
                        + "(inventory_number, name, category_id, size, condition, status) "
                        + "VALUES (?, 'Лыжи', ?, '170', 'NEW', 'AVAILABLE') RETURNING id", number, category);
    }

    /**
     * Выполняет оператор и проверяет, что база отклонила его заданным ограничением.
     *
     * @param constraint имя ограничения, которое должно сработать
     * @param sql текст оператора, который база должна отклонить
     * @param args значения для вопросов оператора, по порядку
     */
    private void assertConstraint(String constraint, String sql, Object... args) {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> database.update(sql, args), "база должна отклонить запись");
        String message = failure.getCause().getMessage();
        assertTrue(message.contains(constraint),
                "ожидалось нарушение ограничения " + constraint + ", а база ответила: " + message);
    }

}
