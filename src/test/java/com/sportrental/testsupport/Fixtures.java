package com.sportrental.testsupport;

import com.sportrental.model.Category;
import com.sportrental.model.Customer;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.Payment;
import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.model.Tariff;
import com.sportrental.model.User;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Готовые объекты предметной области для тестов. Идентификаторы проставляются явно:
 * в юнит-тестах объекты не сохраняются в базу, а сервис сравнивает идентификаторы,
 * поэтому значения должны отличаться у разных записей.
 */
public final class Fixtures {

    /** Закрытый конструктор: готовые объекты создаются статическими методами, экземпляры класса не создаются. */
    private Fixtures() {
    }

    /**
     * Роль с тем же номером, какой у нее в таблице ролей после data.sql.
     *
     * @param name имя роли: CLIENT, STAFF или ADMIN; другое имя получает номер 9
     * @return роль с заданными именем и номером
     */
    public static Role role(String name) {
        Role role = new Role(name);
        long id = switch (name) {
            case Role.CLIENT -> 1L;
            case Role.STAFF -> 2L;
            case Role.ADMIN -> 3L;
            default -> 9L;
        };
        id(role, id);
        return role;
    }

    /**
     * Создает клиента с заданными фамилией, именем и отчеством. Телефон содержит идентификатор, поэтому у клиентов с
     * разными номерами он различается, а электронная почта не заполняется.
     *
     * @param id идентификатор карточки клиента
     * @param fullName фамилия, имя и отчество клиента
     * @return клиент с заданными идентификатором и ФИО
     */
    public static Customer customer(Long id, String fullName) {
        Customer customer = new Customer();
        id(customer, id);
        customer.setFullName(fullName);
        customer.setPhone("+7 900 000-00-0" + id);
        return customer;
    }

    /**
     * Создает учетную запись с заданными логином, ролью и клиентом. Вместо настоящего хеша пароля записывается
     * заглушка, а ФИО и вид каталога остаются пустыми: их тест задает сам, если они ему нужны.
     *
     * @param id идентификатор учетной записи
     * @param login логин учетной записи
     * @param role роль учетной записи: клиент, сотрудник или администратор
     * @param customer карточка клиента; у сотрудника и администратора она не нужна, передается null
     * @return учетная запись с заглушкой вместо хеша пароля
     */
    public static User user(Long id, String login, Role role, Customer customer) {
        User user = new User();
        id(user, id);
        user.setLogin(login);
        user.setPasswordHash("$2a$10$hash");
        user.setRole(role);
        user.setCustomer(customer);
        return user;
    }

    /**
     * Создает категорию с заданным названием и без тарифа. Цены часа и суток тест задает отдельным методом tariff.
     *
     * @param id идентификатор категории
     * @param name название категории, например Лыжи
     * @return категория без тарифа
     */
    public static Category category(Long id, String name) {
        Category category = new Category();
        id(category, id);
        category.setName(name);
        return category;
    }

    /**
     * Создает тариф категории с ценой часа и суток, которые задаются строками и превращаются в числа. Обратная связь
     * не заполняется: сама категория ссылку на тариф не получает.
     *
     * @param id идентификатор тарифа
     * @param category категория, для которой создается тариф
     * @param pricePerHour цена одного часа аренды строкой, например 200.00
     * @param pricePerDay цена одних суток аренды строкой, например 1000.00
     * @return тариф заданной категории с ценами часа и суток
     */
    public static Tariff tariff(Long id, Category category, String pricePerHour, String pricePerDay) {
        Tariff tariff = new Tariff();
        id(tariff, id);
        tariff.setCategory(category);
        tariff.setPricePerHour(new BigDecimal(pricePerHour));
        tariff.setPricePerDay(new BigDecimal(pricePerDay));
        return tariff;
    }

    /**
     * Единица со статусом «Доступна» и состоянием «Хорошее».
     *
     * @param id идентификатор единицы инвентаря
     * @param number инвентарный номер единицы
     * @param name название единицы, например Горные лыжи Salomon
     * @param category категория, к которой относится единица
     * @return единица инвентаря с заданной категорией и размером 170
     */
    public static InventoryItem item(Long id, String number, String name, Category category) {
        InventoryItem item = new InventoryItem();
        id(item, id);
        item.setInventoryNumber(number);
        item.setName(name);
        item.setSize("170");
        item.setCategory(category);
        return item;
    }

    /**
     * Создает единицу инвентаря с заданным статусом, например «В ремонте» или «Списана», когда тесту нужна
     * недоступная единица. Прочие поля такие же, как у варианта без статуса: состояние «Хорошее» и размер 170.
     *
     * @param id идентификатор единицы инвентаря
     * @param number инвентарный номер единицы
     * @param name название единицы, например Горные лыжи Salomon
     * @param category категория, к которой относится единица
     * @param status статус единицы: «Доступна», «В ремонте» или «Списана»
     * @return единица инвентаря с заданным статусом
     */
    public static InventoryItem item(Long id, String number, String name, Category category,
                                    InventoryItem.Status status) {
        InventoryItem item = item(id, number, name, category);
        item.setStatus(status);
        return item;
    }

    /**
     * Создает аренду с заданными сроком и статусом. Общая стоимость равна нулю: рассчитывать ее должен сервис.
     * Сотрудник, оформивший выдачу, и фактическое время возврата остаются пустыми.
     *
     * @param id идентификатор аренды
     * @param customer клиент, который арендует единицу инвентаря
     * @param item арендуемая единица инвентаря
     * @param start время начала аренды; у брони это время, на которое она оформлена
     * @param end плановое время окончания аренды
     * @param status статус аренды: «Забронирована», «Выдана», «Возвращена» или «Истекла»
     * @return аренда с нулевой стоимостью
     */
    public static Rental rental(Long id, Customer customer, InventoryItem item,
                                LocalDateTime start, LocalDateTime end, Rental.Status status) {
        Rental rental = new Rental();
        id(rental, id);
        rental.setCustomer(customer);
        rental.setItem(item);
        rental.setStartTime(start);
        rental.setPlannedEnd(end);
        rental.setStatus(status);
        rental.setTotalCost(BigDecimal.ZERO);
        return rental;
    }

    /**
     * Создает платеж заданного вида с суммой, заданной строкой и превращенной в число. Время платежа всегда одно:
     * 10:00 10 декабря 2026 года — момент остановки часов приложения в интеграционных тестах.
     *
     * @param id идентификатор платежа
     * @param rental аренда, к которой относится платеж
     * @param amount сумма платежа строкой, например 200.00
     * @param kind вид платежа: оплата аренды, штраф за просрочку или штраф за повреждение
     * @return платеж с заданными арендой, суммой и видом
     */
    public static Payment payment(Long id, Rental rental, String amount, Payment.Kind kind) {
        Payment payment = new Payment();
        id(payment, id);
        payment.setRental(rental);
        payment.setAmount(new BigDecimal(amount));
        payment.setKind(kind);
        payment.setPaidAt(LocalDateTime.of(2026, 12, 10, 10, 0));
        return payment;
    }

    /**
     * Задает идентификатор объекта напрямую, через отражение: сеттера у поля нет, а остальным методам класса нужно
     * проставлять номер. Значение null оставляет поле пустым, как делают тесты репозиториев: номер назначит база.
     *
     * @param entity объект предметной области, у которого есть поле id
     * @param id нужный идентификатор или null, если номер должна назначить база
     */
    public static void id(Object entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
    }

}
