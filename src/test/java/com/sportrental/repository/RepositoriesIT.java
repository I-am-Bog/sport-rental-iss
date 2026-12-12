package com.sportrental.repository;

import com.sportrental.model.Category;
import com.sportrental.model.Customer;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.InventoryItem.Condition;
import com.sportrental.model.InventoryItem.Status;
import com.sportrental.model.ItemPhoto;
import com.sportrental.model.Payment;
import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.model.Tariff;
import com.sportrental.model.User;
import com.sportrental.testsupport.Fixtures;
import com.sportrental.testsupport.it.Database;
import com.sportrental.testsupport.it.RepositoryTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.sportrental.model.Rental.Status.ACTIVE;
import static com.sportrental.model.Rental.Status.BOOKED;
import static com.sportrental.model.Rental.Status.EXPIRED;
import static com.sportrental.model.Rental.Status.RETURNED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Запросы репозиториев на настоящей PostgreSQL: поиск без учета регистра с экранированием
 * знаков шаблона, фильтры каталога, подсчет пересечений аренд по срокам, блокировка строки,
 * массовое закрытие просроченных броней и агрегаты для статистики.
 */
class RepositoriesIT extends RepositoryTestBase {

    private static final LocalDateTime NOW = Database.NOW;
    private static final List<Rental.Status> OPEN = List.of(BOOKED, ACTIVE);
    private static final Pageable FIRST_PAGE = PageRequest.of(0, 10);
    private static final Pageable BY_NUMBER = PageRequest.of(0, 10, Sort.by("inventoryNumber"));
    private static final Pageable BY_LOGIN = PageRequest.of(0, 10, Sort.by("login"));

    @Autowired
    private RoleRepository roles;
    @Autowired
    private UserRepository users;
    @Autowired
    private CustomerRepository customers;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private TariffRepository tariffs;
    @Autowired
    private InventoryItemRepository items;
    @Autowired
    private RentalRepository rentals;
    @Autowired
    private PaymentRepository payments;
    @Autowired
    private ItemPhotoRepository photos;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private Role clientRole;
    private Role staffRole;
    private Customer ivanov;
    private Customer petrova;
    private User staff;
    private Category ski;
    private Category skates;
    private InventoryItem ski1;
    private InventoryItem ski2;
    private InventoryItem skate1;

    /**
     * Очищает все таблицы и готовит тестовые данные перед каждым тестом: три роли, клиентов Иванова и Петрову, четыре
     * учетные записи (запись admin заблокирована), категории «Лыжи» и «Коньки» и четыре единицы инвентаря в разных
     * состояниях и статусах. После подготовки изменения сбрасываются в базу командой flush, а память транзакции
     * очищается командой clear, чтобы запросы тестов шли в базу, а не в заранее подготовленные объекты.
     */
    @BeforeEach
    void seed() {
        deleteEverything();

        Role adminRole = roles.save(new Role(Role.ADMIN));
        clientRole = roles.save(new Role(Role.CLIENT));
        staffRole = roles.save(new Role(Role.STAFF));
        ivanov = customers.save(customer("Иванов Пётр Сергеевич", "+7 900 000-00-01", "ivanov@example.ru"));
        petrova = customers.save(customer("Петрова Анна Владимировна", "+7 900 000-00-02", null));
        users.save(Fixtures.user(null, "client", clientRole, ivanov));
        users.save(Fixtures.user(null, "petrova", clientRole, petrova));
        staff = users.save(Fixtures.user(null, "staff", staffRole, null));
        staff.setFullName("Соколов Андрей Викторович");
        users.save(Fixtures.user(null, "admin", adminRole, null)).setEnabled(false);

        ski = categories.save(Fixtures.category(null, "Лыжи"));
        skates = categories.save(Fixtures.category(null, "Коньки"));
        ski1 = items.save(item("SKI-001", "Горные лыжи Salomon", ski, "170", Condition.GOOD, Status.AVAILABLE));
        ski2 = items.save(item("SKI-002", "Горные лыжи Fischer", ski, "160", Condition.DAMAGED, Status.IN_REPAIR));
        skate1 = items.save(item("SKATE-001", "Коньки Bauer", skates, "42", Condition.GOOD, Status.AVAILABLE));
        items.save(item("SKATE-002", "Коньки Jackson", skates, "39", Condition.WORN, Status.WRITTEN_OFF));
        entityManager.flush();
        entityManager.clear();
    }

    /** Роль находится по имени. */
    @Test
    @DisplayName("роль находится по имени")
    void roleByName() {
        assertEquals("ADMIN", roles.findByName("ADMIN").orElseThrow().getName());
        assertTrue(roles.findByName("CLIENT").isPresent());
        assertTrue(roles.findByName("BOSS").isEmpty());
    }

    /** Учетная запись читается по логину точно, а занятость логина проверяется без учета регистра. */
    @Test
    @DisplayName("учетная запись читается по логину точно, а занятость логина проверяется без учета регистра")
    void userByLogin() {
        assertEquals("client", users.findByLogin("client").orElseThrow().getLogin());
        assertTrue(users.findByLogin("Client").isEmpty());
        assertTrue(users.existsByLoginIgnoreCase("ADMIN"));
        assertFalse(users.existsByLoginIgnoreCase("nobody"));
        assertEquals(List.of("client"), userLogins(users.findAllByCustomerId(ivanov.getId())));
        assertTrue(users.findAllByCustomerId(customerWithoutAccount().getId()).isEmpty());
    }

    /** Учетные записи ищутся по логину, сотруднику и карточке клиента, фильтруются по роли и блокировке. */
    @Test
    @DisplayName("учетные записи ищутся по логину, сотруднику и карточке клиента, фильтруются по роли и блокировке")
    void userSearch() {
        assertEquals(List.of("staff"), logins(users.search("%staff%", null, null, BY_LOGIN)));
        assertEquals(List.of("staff"), logins(users.search("%Соколо%", null, null, BY_LOGIN)));
        assertEquals(List.of("petrova"), logins(users.search("%петров%", null, null, BY_LOGIN)));
        assertEquals(List.of("staff"), logins(users.search(null, staffRole.getId(), null, BY_LOGIN)));
        assertEquals(List.of("client", "petrova"), logins(users.search(null, clientRole.getId(), null, BY_LOGIN)));
        assertEquals(List.of("admin"), logins(users.search(null, null, false, BY_LOGIN)));
        assertEquals(List.of("client", "petrova", "staff"), logins(users.search(null, null, true, BY_LOGIN)));
        assertEquals(0, users.search("%ничего%", null, null, BY_LOGIN).getTotalElements());

        Page<User> page = users.search(null, null, null, PageRequest.of(0, 2, Sort.by("login")));
        assertEquals(4, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals(List.of("admin", "client"), logins(page));
    }

    /** Клиенты ищутся по фамилии, телефону и почте без учета регистра. */
    @Test
    @DisplayName("клиенты ищутся по фамилии, телефону и почте без учета регистра")
    void customerSearch() {
        customers.save(customer("Ольга Кузнецова", "+7 910 200-33-44", "o.kuznetsova@Rental.Example"));

        assertEquals(List.of("Ольга Кузнецова"), names(customers.search("%кузнец%", FIRST_PAGE)));
        assertEquals(List.of("Ольга Кузнецова"), names(customers.search("%200-33%", FIRST_PAGE)));
        assertEquals(List.of("Ольга Кузнецова"), names(customers.search("%@rental.example%", FIRST_PAGE)));
        assertEquals(0, customers.search("%ничего%", FIRST_PAGE).getTotalElements());
        assertEquals(3, customers.search(null, FIRST_PAGE).getTotalElements());
    }

    /** Знаки % и _ в строке поиска ищутся буквально, а не как шаблоны. */
    @Test
    @DisplayName("знаки % и _ в строке поиска ищутся буквально, а не как шаблоны")
    void searchEscapesWildcards() {
        customers.save(customer("100% гарантия", "+7 910 100-00-01", null));
        customers.save(customer("100x гарантия", "+7 910 100-00-02", null));
        customers.save(customer("Смирнов_Денис", "+7 910 100-00-03", null));
        customers.save(customer("Смирнов Денис", "+7 910 100-00-04", null));

        assertEquals(List.of("100% гарантия"), names(customers.search("%100\\%%", FIRST_PAGE)));
        assertEquals(2, customers.search("%100% гарантия", FIRST_PAGE).getTotalElements(), "без экранирования % подходит любой текст");
        assertEquals(List.of("Смирнов_Денис"), names(customers.search("%Смирнов\\_Денис%", FIRST_PAGE)));
        assertEquals(2, customers.search("%Смирнов_Денис%", FIRST_PAGE).getTotalElements(),
                "без экранирования _ подходит и пробел");
    }

    /** Удаленные карточки не попадают в список для выдачи, но остаются в общем списке. */
    @Test
    @DisplayName("удаленные карточки не попадают в список для выдачи, но остаются в общем списке")
    void deletedCustomers() {
        Customer deleted = customer("Сидоров Алексей Николаевич", "+7 900 000-00-03", null);
        deleted.setDeleted(true);
        customers.save(deleted);
        entityManager.flush();
        entityManager.clear();

        assertEquals(3, customers.findAllByOrderByFullNameAsc().size());
        assertEquals(List.of("Иванов Пётр Сергеевич", "Петрова Анна Владимировна"),
                fullNames(customers.findByDeletedFalseOrderByFullNameAsc()));
    }

    /** Каталог фильтруется по строке поиска, категории, состоянию и статусу. */
    @Test
    @DisplayName("каталог фильтруется по строке поиска, категории, состоянию и статусу")
    void itemSearch() {
        assertEquals(List.of("SKI-001"), numbers(items.search("%salomon%", null, null, null, BY_NUMBER)));
        assertEquals(List.of("SKI-001", "SKI-002"), numbers(items.search("%ski-00%", null, null, null, BY_NUMBER)));
        assertEquals(List.of("SKI-002"), numbers(items.search("%160%", null, null, null, BY_NUMBER)));
        assertEquals(List.of("SKATE-001", "SKATE-002"),
                numbers(items.search(null, skates.getId(), null, null, BY_NUMBER)));
        assertEquals(List.of("SKATE-002"), numbers(items.search(null, null, Condition.WORN, null, BY_NUMBER)));
        assertEquals(List.of("SKI-002"), numbers(items.search(null, null, null, Status.IN_REPAIR, BY_NUMBER)));
        assertEquals(List.of("SKATE-001", "SKI-001"),
                numbers(items.search("%и%", null, Condition.GOOD, Status.AVAILABLE, BY_NUMBER)));
        assertEquals(List.of(), numbers(items.search("%коньки%", skates.getId(), Condition.WORN,
                Status.AVAILABLE, BY_NUMBER)));
    }

    /** Инвентарь находится по номеру без учета регистра и считается по категориям. */
    @Test
    @DisplayName("инвентарь находится по номеру без учета регистра и считается по категориям")
    void itemLookups() {
        assertEquals("SKI-002", items.findByInventoryNumberIgnoreCase("ski-002").orElseThrow().getInventoryNumber());
        assertTrue(items.findByInventoryNumberIgnoreCase("SKI-999").isEmpty());
        assertEquals(List.of("Горные лыжи Salomon", "Коньки Bauer"),
                items.findByStatusOrderByName(Status.AVAILABLE).stream().map(InventoryItem::getName).toList());

        Map<Long, Long> counts = items.countByCategory().stream().collect(Collectors.toMap(
                row -> (Long) row[0], row -> (Long) row[1]));
        assertEquals(Map.of(ski.getId(), 2L, skates.getId(), 2L), counts);
    }

    /** Категории читаются по алфавиту и находятся без учета регистра. */
    @Test
    @DisplayName("категории читаются по алфавиту и находятся без учета регистра")
    void categories() {
        categories.save(Fixtures.category(null, "Велосипеды"));
        entityManager.flush();

        assertEquals(List.of("Велосипеды", "Коньки", "Лыжи"),
                categories.findAllByOrderByNameAsc().stream().map(Category::getName).toList());
        assertEquals("Лыжи", categories.findByNameIgnoreCase("ЛЫЖИ").orElseThrow().getName());
        assertTrue(categories.existsByNameIgnoreCase("коньки"));
        assertFalse(categories.existsByNameIgnoreCase("Самокаты"));
    }

    /** Тариф находится по категории, список тарифов читается вместе с категориями. */
    @Test
    @DisplayName("тариф находится по категории, список тарифов читается вместе с категориями")
    void tariffs() {
        tariffs.save(Fixtures.tariff(null, ski, "300", "1200"));
        tariffs.save(Fixtures.tariff(null, skates, "200", "700"));
        entityManager.flush();
        entityManager.clear();

        Tariff found = tariffs.findByCategoryId(ski.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("1200.00").compareTo(found.getPricePerDay()));
        assertTrue(tariffs.findByCategoryId(99L).isEmpty());

        List<Tariff> all = tariffs.searchWithCategory(null);
        assertEquals(List.of("Коньки", "Лыжи"), all.stream().map(t -> t.getCategory().getName()).sorted().toList());
        assertEquals(1, tariffs.searchWithCategory("%кон%").size());
    }

    /** Аренды ищутся по клиенту, статусу и строке с сортировкой и разбиением на страницы. */
    @Test
    @DisplayName("аренды ищутся по клиенту, статусу и строке с сортировкой и разбиением на страницы")
    void rentalSearch() {
        saveRental(ivanov, ski1, NOW.plusHours(1), NOW.plusHours(3), BOOKED);
        saveRental(ivanov, skate1, NOW.minusHours(1), NOW.plusHours(2), ACTIVE);
        saveReturned(petrova, ski2, NOW.minusDays(2), NOW.minusDays(1), NOW.minusDays(1));

        assertEquals(List.of(BOOKED, ACTIVE), statuses(rentals.search(ivanov.getId(), null, null,
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "startTime")))));
        assertEquals(List.of("Петрова Анна Владимировна"), customerNames(rentals.search(null, RETURNED, null, FIRST_PAGE)));
        assertEquals(List.of("SKI-001"), itemNumbers(rentals.search(null, null, "%Salomon%", FIRST_PAGE)));
        assertEquals(List.of("SKATE-001"), itemNumbers(rentals.search(null, null, "%skate%", FIRST_PAGE)));
        assertEquals(0, rentals.search(null, EXPIRED, null, FIRST_PAGE).getTotalElements());

        Page<Rental> page = rentals.search(null, null, null, PageRequest.of(0, 1, Sort.by("startTime")));
        assertEquals(3, page.getTotalElements());
        assertEquals(3, page.getTotalPages());
        assertEquals(1, page.getContent().size());
    }

    /** Число аренд единицы на срок считают только пересекающиеся открытые аренды. */
    @Test
    @DisplayName("число аренд единицы на срок считают только пересекающиеся открытые аренды")
    void overlappingRentals() {
        Rental booked = saveRental(ivanov, ski1, NOW.plusHours(1), NOW.plusHours(3), BOOKED);
        saveReturned(petrova, ski1, NOW.minusDays(1), NOW.minusDays(1).plusHours(2), NOW.minusDays(1).plusHours(2));
        saveRental(ivanov, ski2, NOW.plusHours(1), NOW.plusHours(3), EXPIRED);

        assertEquals(1, overlapping(ski1, NOW.plusMinutes(30), NOW.plusHours(2).plusMinutes(30)));
        assertEquals(1, overlapping(ski1, NOW, NOW.plusHours(1).plusMinutes(30)));
        assertEquals(1, overlapping(ski1, NOW.plusHours(2).plusMinutes(30), NOW.plusHours(4)));
        assertEquals(0, overlapping(ski1, NOW, NOW.plusHours(1)), "соприкосновение с началом не пересечение");
        assertEquals(0, overlapping(ski1, NOW.plusHours(3), NOW.plusHours(5)), "соприкосновение с концом не пересечение");
        assertEquals(0, overlapping(ski1, NOW.minusDays(1).plusMinutes(30), NOW.minusDays(1).plusHours(1)),
                "закрытые аренды единицу не занимают");
        assertEquals(0, rentals.countOverlapping(ski1.getId(), OPEN, ACTIVE,
                NOW.plusHours(1).plusMinutes(30), NOW.plusHours(2), booked.getId()), "свою бронь при правке не считают");
        assertEquals(0, overlapping(ski2, NOW, NOW.plusDays(1)), "истекшая бронь единицу не занимает");
    }

    /** Выданный инвентарь считается занятым, даже если срок аренды уже прошел. */
    @Test
    @DisplayName("выданный инвентарь считается занятым, даже если срок аренды уже прошел")
    void issuedItemStaysBusy() {
        saveRental(ivanov, skate1, NOW.minusHours(2), NOW.minusHours(1), ACTIVE);

        assertEquals(1, overlapping(skate1, NOW, NOW.plusHours(2)));
        assertEquals(1, overlapping(skate1, NOW.plusDays(1), NOW.plusDays(2)));
        assertEquals(0, overlapping(skate1, NOW.minusHours(4), NOW.minusHours(3)));
    }

    /** Открытые аренды нескольких единиц читаются одним запросом по возрастанию срока. */
    @Test
    @DisplayName("открытые аренды нескольких единиц читаются одним запросом по возрастанию срока")
    void openRentalsOfItems() {
        saveRental(ivanov, ski1, NOW.plusHours(1), NOW.plusHours(3), BOOKED);
        saveRental(ivanov, skate1, NOW.minusHours(2), NOW.minusHours(1), ACTIVE);
        saveReturned(petrova, ski2, NOW.minusDays(1), NOW.plusDays(1), NOW);

        List<RentalRepository.OpenRental> open =
                rentals.findOpenByItemIds(List.of(ski1.getId(), ski2.getId(), skate1.getId()), OPEN);

        assertEquals(2, open.size());
        assertEquals(skate1.getId(), open.get(0).getItemId());
        assertEquals(ACTIVE, open.get(0).getStatus());
        assertEquals(NOW.minusHours(1), open.get(0).getPlannedEnd());
        assertEquals(ski1.getId(), open.get(1).getItemId());
        assertEquals(BOOKED, open.get(1).getStatus());
        assertTrue(rentals.findOpenByItemIds(List.of(ski2.getId()), OPEN).isEmpty());
    }

    /** Считаются и находятся открытые брони клиента и аренды, выданные сотрудником. */
    @Test
    @DisplayName("считаются и находятся открытые брони клиента и аренды, выданные сотрудником")
    void customerAndStaffRentals() {
        saveRental(ivanov, ski1, NOW.plusHours(1), NOW.plusHours(3), BOOKED);
        saveRental(ivanov, ski2, NOW.plusHours(2), NOW.plusHours(4), BOOKED);
        saveReturned(petrova, ski1, NOW.minusDays(1), NOW.minusDays(1).plusHours(2), NOW.minusDays(1).plusHours(2));
        saveRental(petrova, ski2, NOW.minusDays(3), NOW.minusDays(2), EXPIRED);

        assertEquals(2, rentals.countByCustomerIdAndStatus(ivanov.getId(), BOOKED));
        assertTrue(rentals.existsByCustomerIdAndStatusIn(ivanov.getId(), OPEN));
        assertFalse(rentals.existsByCustomerIdAndStatusIn(ivanov.getId(), List.of(ACTIVE)));
        assertFalse(rentals.existsByCustomerIdAndStatusIn(petrova.getId(), OPEN));
        assertFalse(rentals.existsByStaffUser(staff));

        Rental issued = saveRental(petrova, ski1, NOW, NOW.plusHours(2), ACTIVE);
        issued.setStaffUser(staff);
        entityManager.flush();
        assertTrue(rentals.existsByStaffUser(staff));
    }

    /** Просроченные брони закрываются одним оператором, остальные аренды не трогаются. */
    @Test
    @DisplayName("просроченные брони закрываются одним оператором, остальные аренды не трогаются")
    void expireOverdue() {
        saveRental(ivanov, ski1, NOW.minusHours(2), NOW, BOOKED);
        saveRental(ivanov, ski2, NOW.minusHours(2), NOW.minusMinutes(1), BOOKED);
        saveRental(petrova, ski1, NOW.plusHours(1), NOW.plusHours(2), BOOKED);
        saveRental(petrova, ski2, NOW.minusHours(3), NOW.minusHours(2), ACTIVE);
        entityManager.flush();
        entityManager.clear();

        assertEquals(2, rentals.expireOverdue(BOOKED, EXPIRED, NOW));
        entityManager.clear();
        assertEquals(2, rentals.search(null, EXPIRED, null, FIRST_PAGE).getTotalElements());
        assertEquals(1, rentals.search(null, BOOKED, null, FIRST_PAGE).getTotalElements());
        assertEquals(1, rentals.search(null, ACTIVE, null, FIRST_PAGE).getTotalElements());
    }

    /** Аренда блокируется для изменения: другая транзакция не забирает ее сразу. */
    @Test
    @DisplayName("аренда блокируется для изменения: другая транзакция не забирает ее сразу")
    void pessimisticLock() {
        Rental rental = saveRental(ivanov, ski1, NOW.plusHours(1), NOW.plusHours(3), BOOKED);
        // строку должна увидеть транзакция другого подключения, поэтому подготовка фиксируется
        TestTransaction.flagForCommit();
        TestTransaction.end();
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                assertTrue(rentals.findByIdForUpdate(rental.getId()).isPresent());
                IllegalStateException failure = assertThrows(IllegalStateException.class,
                        () -> database.scalar("SELECT status FROM rentals WHERE id = ? FOR UPDATE NOWAIT", rental.getId()));
                assertTrue(failure.getCause().getMessage().contains("lock"), failure.getCause().getMessage());
                assertTrue(rentals.findByIdForUpdate(99L).isEmpty());
            });
            assertEquals("BOOKED", database.scalar(
                    "SELECT status FROM rentals WHERE id = ? FOR UPDATE NOWAIT", rental.getId()),
                    "после завершения транзакции блокировка снята");
        } finally {
            deleteEverything();
        }
    }

    /** Для среднего времени аренды читаются начало и фактический возврат. */
    @Test
    @DisplayName("для среднего времени аренды читаются начало и фактический возврат")
    void durations() {
        saveReturned(ivanov, ski1, NOW.minusHours(3), NOW.minusHours(1), NOW);
        saveReturned(petrova, ski2, NOW.minusHours(5), NOW.minusHours(3), NOW.plusHours(2));
        saveRental(ivanov, ski2, NOW, NOW.plusHours(2), ACTIVE);
        entityManager.flush();

        List<Object[]> rows = rentals.findStartAndEndByStatus(RETURNED, NOW, NOW.plusHours(3));
        assertEquals(2, rows.size());
        assertEquals(Map.of(NOW.minusHours(3), NOW, NOW.minusHours(5), NOW.plusHours(2)), durationsOf(rows));
        assertEquals(List.of(NOW.minusHours(5)), starts(rentals.findStartAndEndByStatus(RETURNED, NOW.plusMinutes(1), NOW.plusHours(3))),
                "нижняя граница периода не входит");
        assertTrue(rentals.findStartAndEndByStatus(RETURNED, NOW.plusHours(3), NOW.plusDays(1)).isEmpty());
    }

    /** Популярность категорий считается по началу аренды, без истекших броней. */
    @Test
    @DisplayName("популярность категорий считается по началу аренды, без истекших броней")
    void rentalsByCategory() {
        saveReturned(ivanov, ski1, NOW, NOW.plusHours(2), NOW.plusHours(2));
        saveRental(ivanov, ski2, NOW.minusHours(1), NOW.plusHours(1), ACTIVE);
        saveRental(petrova, skate1, NOW.minusHours(1), NOW.plusHours(1), EXPIRED);
        saveRental(petrova, skate1, NOW, NOW.plusHours(1), BOOKED);

        List<RentalRepository.CategoryCount> popular =
                rentals.countRentalsByCategory(NOW.minusHours(1), NOW.plusHours(3), EXPIRED);

        assertEquals(List.of("Лыжи", "Коньки"),
                popular.stream().map(RentalRepository.CategoryCount::getCategory).toList());
        assertEquals(2L, popular.get(0).getRentals());
        assertEquals(1L, popular.get(1).getRentals());
        assertTrue(rentals.countRentalsByCategory(NOW.plusDays(1), NOW.plusDays(2), EXPIRED).isEmpty());
    }

    /** Выручка суммируется по времени платежа за полуоткрытый период. */
    @Test
    @DisplayName("выручка суммируется по времени платежа за полуоткрытый период")
    void paymentSum() {
        Rental first = saveRental(ivanov, ski1, NOW.minusHours(1), NOW.plusHours(1), ACTIVE);
        Rental second = saveRental(petrova, ski2, NOW.minusHours(1), NOW.plusHours(1), ACTIVE);
        savePayment(first, "1000.00", Payment.Kind.RENT, NOW.minusMinutes(1));
        savePayment(first, "250.00", Payment.Kind.LATE_FEE, NOW);
        savePayment(second, "700.00", Payment.Kind.RENT, NOW.plusHours(2));
        entityManager.flush();

        assertEquals(0, new BigDecimal("950.00").compareTo(payments.sumAmountBetween(NOW, NOW.plusHours(3))));
        assertEquals(0, new BigDecimal("1000.00").compareTo(payments.sumAmountBetween(NOW.minusDays(1), NOW)));
        assertNull(payments.sumAmountBetween(NOW.plusDays(1), NOW.plusDays(2)));
        assertEquals(List.of("1000.00", "250.00"), amounts(payments.findByRentalIdOrderByIdAsc(first.getId())));
        assertEquals(3, payments.findByRentalIdInOrderByIdAsc(List.of(first.getId(), second.getId())).size());
    }

    /** Фотография хранится в базе целиком и удаляется вместе с единицей инвентаря. */
    @Test
    @DisplayName("фотография хранится в базе целиком и удаляется вместе с единицей инвентаря")
    void photos() {
        byte[] picture = new byte[300];
        for (int i = 0; i < picture.length; i++) {
            picture[i] = (byte) i;
        }
        photos.save(photo(ski1.getId(), picture));
        photos.saveAndFlush(photo(ski2.getId(), new byte[]{1, 2, 3}));
        entityManager.clear();

        assertTrue(photos.existsByItemId(ski1.getId()));
        assertFalse(photos.existsByItemId(skate1.getId()));
        assertEquals(1, photos.findByItemIdIn(List.of(ski1.getId(), skate1.getId())).size());
        ItemPhoto stored = photos.findByItemId(ski1.getId()).orElseThrow();
        assertEquals("image/jpeg", stored.getContentType());
        assertTrue(Arrays.equals(picture, stored.getData()));

        photos.deleteByItemId(ski2.getId());
        assertTrue(photos.findByItemId(ski2.getId()).isEmpty());

        items.delete(ski1);
        entityManager.flush();
        assertFalse(photos.existsByItemId(ski1.getId()), "база удаляет фотографии вместе с единицей");
    }

    /**
     * Создает несохраненную единицу инвентаря без идентификатора: объект собирает метод item из Fixtures, а размер и
     * состояние задаются отдельно.
     *
     * @param number инвентарный номер единицы
     * @param name название единицы
     * @param category категория, к которой относится единица
     * @param size размер единицы, например 170
     * @param condition состояние единицы: «Новое», «Хорошее», «Изношенное» или «Требует ремонта»
     * @param status статус единицы: «Доступна», «В ремонте» или «Списана»
     * @return единица инвентаря с заданными полями
     */
    private static InventoryItem item(String number, String name, Category category, String size,
                                      Condition condition, Status status) {
        InventoryItem item = Fixtures.item(null, number, name, category, status);
        item.setSize(size);
        item.setCondition(condition);
        return item;
    }

    /**
     * Создает несохраненное фото инвентаря с типом содержимого image/jpeg.
     *
     * @param itemId номер единицы инвентаря, к которой относится фото
     * @param data байты снимка
     * @return фото инвентаря с заданными данными
     */
    private static ItemPhoto photo(Long itemId, byte[] data) {
        ItemPhoto photo = new ItemPhoto();
        photo.setItemId(itemId);
        photo.setData(data);
        photo.setContentType("image/jpeg");
        return photo;
    }

    /**
     * Сохраняет клиента без учетной записи — Сидорова Алексея Николаевича — и возвращает его карточку: нужен там, где
     * проверяется работа с клиентом, у которого нет учетной записи.
     *
     * @return сохраненная карточка клиента без учетной записи
     */
    private Customer customerWithoutAccount() {
        return customers.save(customer("Сидоров Алексей Николаевич", "+7 900 000-00-03", null));
    }

    /**
     * Создает несохраненную карточку клиента с заданными ФИО, телефоном и почтой.
     *
     * @param fullName фамилия, имя и отчество клиента
     * @param phone телефон клиента
     * @param email почта клиента или null, если почты нет
     * @return карточка клиента без идентификатора
     */
    private static Customer customer(String fullName, String phone, String email) {
        Customer customer = new Customer();
        customer.setFullName(fullName);
        customer.setPhone(phone);
        customer.setEmail(email);
        return customer;
    }

    /**
     * Сохраняет аренду с заданными сроком и статусом и возвращает ее. Объект собирает метод rental из Fixtures,
     * поэтому стоимость аренды равна нулю, а сотрудник и фактический возврат не заполнены.
     *
     * @param customer клиент, который арендует единицу
     * @param item арендуемая единица инвентаря
     * @param start время начала аренды
     * @param end плановое время окончания аренды
     * @param status статус аренды: «Забронирована», «Выдана», «Возвращена» или «Истекла»
     * @return сохраненная аренда
     */
    private Rental saveRental(Customer customer, InventoryItem item, LocalDateTime start,
                             LocalDateTime end, Rental.Status status) {
        return rentals.save(Fixtures.rental(null, customer, item, start, end, status));
    }

    /**
     * Завершенная аренда: база требует, чтобы у аренды со статусом «Возвращена» был фактический
     * срок возврата, поэтому {@code actual_end} задается до вставки строки.
     *
     * @param customer клиент, который арендовал единицу
     * @param item возвращенная единица инвентаря
     * @param start время начала аренды
     * @param plannedEnd плановое время окончания аренды
     * @param actualEnd фактическое время возврата
     * @return сохраненная аренда со статусом «Возвращена»
     */
    private Rental saveReturned(Customer customer, InventoryItem item, LocalDateTime start,
                                LocalDateTime plannedEnd, LocalDateTime actualEnd) {
        Rental rental = Fixtures.rental(null, customer, item, start, plannedEnd, RETURNED);
        rental.setActualEnd(actualEnd);
        return rentals.save(rental);
    }

    /** Удаляет все строки тестовых данных; нужен там, где подготовка была зафиксирована в базе. */
    private void deleteEverything() {
        payments.deleteAllInBatch();
        rentals.deleteAllInBatch();
        photos.deleteAllInBatch();
        items.deleteAllInBatch();
        tariffs.deleteAllInBatch();
        categories.deleteAllInBatch();
        users.deleteAllInBatch();
        customers.deleteAllInBatch();
        roles.deleteAllInBatch();
    }

    /**
     * Сохраняет платеж заданного вида у аренды: сумму и вид собирает метод payment из Fixtures, а время платежа
     * задается отдельно, чтобы проверять подсчет выручки за период.
     *
     * @param rental аренда, к которой относится платеж
     * @param amount сумма платежа строкой, например 1000.00
     * @param kind вид платежа: «Оплата аренды», «Штраф за просрочку» или «Штраф за повреждение»
     * @param paidAt время платежа
     */
    private void savePayment(Rental rental, String amount, Payment.Kind kind, LocalDateTime paidAt) {
        Payment payment = Fixtures.payment(null, rental, amount, kind);
        payment.setPaidAt(paidAt);
        payments.save(payment);
    }

    /**
     * Считает брони и выданные аренды единицы, пересекающиеся с заданным сроком, не исключая ни одну аренду из
     * подсчета: так тесты проверяют пересечение аренд по срокам.
     *
     * @param item единица инвентаря, занятость которой проверяется
     * @param start начало проверяемого срока
     * @param end окончание проверяемого срока
     * @return число открытых аренд единицы, пересекающихся со сроком
     */
    private long overlapping(InventoryItem item, LocalDateTime start, LocalDateTime end) {
        return rentals.countOverlapping(item.getId(), OPEN, ACTIVE, start, end, null);
    }

    /**
     * Превращает строки результата запроса в карту «время начала аренды — время фактического возврата».
     *
     * @param rows строки результата запроса со сроками завершенных аренд
     * @return карта «начало аренды — фактический возврат»
     */
    private static Map<LocalDateTime, LocalDateTime> durationsOf(List<Object[]> rows) {
        return rows.stream().collect(Collectors.toMap(row -> (LocalDateTime) row[0], row -> (LocalDateTime) row[1]));
    }

    /**
     * Извлекает из строк результата запроса время начала аренды.
     *
     * @param rows строки результата запроса со сроками завершенных аренд
     * @return время начала аренды в порядке строк
     */
    private static List<LocalDateTime> starts(List<Object[]> rows) {
        return rows.stream().map(row -> (LocalDateTime) row[0]).toList();
    }

    /**
     * Извлекает логины учетных записей из страницы результата.
     *
     * @param page страница учетных записей
     * @return логины в порядке строк страницы
     */
    private static List<String> logins(Page<User> page) {
        return page.getContent().stream().map(User::getLogin).toList();
    }

    /**
     * Извлекает логины учетных записей из списка.
     *
     * @param list учетные записи
     * @return логины в порядке списка
     */
    private static List<String> userLogins(List<User> list) {
        return list.stream().map(User::getLogin).toList();
    }

    /**
     * Извлекает ФИО клиентов из страницы результата.
     *
     * @param page страница клиентов
     * @return фамилия, имя и отчество клиентов в порядке строк страницы
     */
    private static List<String> names(Page<Customer> page) {
        return fullNames(page.getContent());
    }

    /**
     * Извлекает ФИО клиентов из списка.
     *
     * @param customers клиенты
     * @return фамилия, имя и отчество клиентов в порядке списка
     */
    private static List<String> fullNames(List<Customer> customers) {
        return customers.stream().map(Customer::getFullName).toList();
    }

    /**
     * Извлекает инвентарные номера единиц из страницы каталога.
     *
     * @param page страница единиц инвентаря
     * @return инвентарные номера в порядке строк страницы
     */
    private static List<String> numbers(Page<InventoryItem> page) {
        return page.getContent().stream().map(InventoryItem::getInventoryNumber).toList();
    }

    /**
     * Извлекает статусы аренд из страницы результата.
     *
     * @param page страница аренд
     * @return статусы в порядке строк страницы
     */
    private static List<Rental.Status> statuses(Page<Rental> page) {
        return page.getContent().stream().map(Rental::getStatus).toList();
    }

    /**
     * Извлекает ФИО клиентов из страницы аренд.
     *
     * @param page страница аренд
     * @return фамилия, имя и отчество клиентов в порядке строк страницы
     */
    private static List<String> customerNames(Page<Rental> page) {
        return page.getContent().stream().map(rental -> rental.getCustomer().getFullName()).toList();
    }

    /**
     * Извлекает инвентарные номера единиц из страницы аренд.
     *
     * @param page страница аренд
     * @return инвентарные номера в порядке строк страницы
     */
    private static List<String> itemNumbers(Page<Rental> page) {
        return page.getContent().stream().map(rental -> rental.getItem().getInventoryNumber()).toList();
    }

    /**
     * Превращает платежи из списка в строки их сумм.
     *
     * @param list платежи
     * @return суммы платежей строками в порядке списка
     */
    private static List<String> amounts(List<Payment> list) {
        return list.stream().map(payment -> payment.getAmount().toPlainString()).toList();
    }

}
