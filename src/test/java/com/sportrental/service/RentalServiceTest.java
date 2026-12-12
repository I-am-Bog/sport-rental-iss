package com.sportrental.service;

import com.sportrental.model.Category;
import com.sportrental.model.Customer;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.Payment;
import com.sportrental.model.Rental;
import com.sportrental.model.Rental.Status;
import com.sportrental.model.Role;
import com.sportrental.model.Tariff;
import com.sportrental.model.User;
import com.sportrental.repository.CustomerRepository;
import com.sportrental.repository.InventoryItemRepository;
import com.sportrental.repository.PaymentRepository;
import com.sportrental.repository.RentalRepository;
import com.sportrental.repository.TariffRepository;
import com.sportrental.testsupport.TestClock;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.sportrental.testsupport.Checks.notAvailable;
import static com.sportrental.testsupport.Checks.notFound;
import static com.sportrental.testsupport.Checks.refused;
import static com.sportrental.testsupport.Fixtures.category;
import static com.sportrental.testsupport.Fixtures.customer;
import static com.sportrental.testsupport.Fixtures.item;
import static com.sportrental.testsupport.Fixtures.payment;
import static com.sportrental.testsupport.Fixtures.rental;
import static com.sportrental.testsupport.Fixtures.role;
import static com.sportrental.testsupport.Fixtures.tariff;
import static com.sportrental.testsupport.Fixtures.user;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка правил аренды в изоляции от базы: формулы стоимости и штрафов, проверки сроков,
 * лимит броней, занятость инвентаря, выдача и прием. Хранилища заменяются заглушками,
 * время — часами {@link com.sportrental.testsupport.TestClock}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RentalServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 10, 0);
    private static final LocalDateTime IN_AN_HOUR = NOW.plusHours(1);
    private static final LocalDateTime IN_TWO_HOURS = NOW.plusHours(2);
    private static final LocalDateTime TOMORROW = NOW.plusDays(1).plusHours(1);
    private static final BigDecimal K = new BigDecimal("1.5");
    private static final int MAX_BOOKINGS = 5;
    private static final int HORIZON_MONTHS = 2;
    private static final Pageable FIRST_PAGE = PageRequest.of(0, ListParams.PAGE_SIZE);
    private static final List<Status> OPEN = List.of(Status.BOOKED, Status.ACTIVE);

    @Mock private RentalRepository rentalRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private TariffRepository tariffRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private UserService userService;
    @Mock private EntityManager entityManager;

    private final TestClock clock = new TestClock(NOW);

    private RentalService service;

    private Category ski;
    private Tariff skiTariff;
    private InventoryItem skiSalomon;
    private InventoryItem skiFischer;
    private Customer ivanov;
    private User client;
    private User staff;
    private Role clientRole;

    /**
     * Создает проверяемую службу аренды с заглушками хранилищ, заглушкой менеджера сущностей и остановленными часами;
     * службе переданы коэффициент штрафа 1.5, лимит 5 открытых броней и горизонт бронирования 2 месяца. Готовит роль
     * клиента, категорию «Лыжи» с тарифом, две единицы, карточку клиента Иванова и учетные записи client и staff.
     * Заглушки возвращают сохраняемые аренды и платежи без изменений, находят объекты по номерам и выдают текущего
     * пользователя по логину.
     */
    @BeforeEach
    void setUp() {
        clock.set(NOW);
        service = new RentalService(rentalRepository, paymentRepository, tariffRepository,
                inventoryItemRepository, customerRepository, userService, new AppTime(clock),
                K, MAX_BOOKINGS, HORIZON_MONTHS);
        ReflectionTestUtils.setField(service, "entityManager", entityManager);

        clientRole = role(Role.CLIENT);
        ski = category(1L, "Лыжи");
        skiTariff = tariff(10L, ski, "200.00", "1000.00");
        skiSalomon = item(101L, "SKI-001", "Горные лыжи Salomon", ski);
        skiFischer = item(102L, "SKI-002", "Горные лыжи Fischer", ski);
        ivanov = customer(5L, "Иванов Пётр Сергеевич");
        client = user(3L, "client", clientRole, ivanov);
        staff = user(2L, "staff", role(Role.STAFF), null);

        when(userService.getCurrent("client")).thenReturn(client);
        when(userService.getCurrent("staff")).thenReturn(staff);
        when(inventoryItemRepository.findById(101L)).thenReturn(Optional.of(skiSalomon));
        when(inventoryItemRepository.findById(102L)).thenReturn(Optional.of(skiFischer));
        when(inventoryItemRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(skiSalomon));
        when(inventoryItemRepository.findByIdForUpdate(102L)).thenReturn(Optional.of(skiFischer));
        when(tariffRepository.findByCategoryId(1L)).thenReturn(Optional.of(skiTariff));
        when(rentalRepository.save(any(Rental.class))).thenAnswer(call -> call.getArgument(0));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(call -> call.getArgument(0));
    }

    /**
     * Сверяет расчет стоимости аренды с ожидаемыми значениями: число суток и часов остатка, цены остатка и итог.
     *
     * @param estimate проверяемый расчет стоимости
     * @param days ожидаемое число полных суток
     * @param hours ожидаемое число часов остатка
     * @param rest ожидаемая стоимость остатка строкой
     * @param dayPrice ожидаемый признак того, что остаток оценен по цене суток, а не по цене часов
     * @param hoursCost ожидаемая стоимость часов остатка строкой
     * @param total ожидаемый итог стоимости строкой
     */
    private static void assertEstimate(RentalService.Estimate estimate, long days, long hours,
                                       String rest, boolean dayPrice, String hoursCost, String total) {
        assertEquals(days, estimate.fullDays());
        assertEquals(hours, estimate.restHours());
        assertEquals(new BigDecimal(rest), estimate.restCost());
        assertEquals(dayPrice, estimate.restUsesDayPrice());
        assertEquals(new BigDecimal(hoursCost), estimate.restHoursCost());
        assertEquals(new BigDecimal(total), estimate.total());
    }

    /**
     * Строка результата запроса открытых аренд для теста отметок о занятости: номер единицы инвентаря, статус
     * открытой аренды и плановый срок окончания. Реализует интерфейс строки запроса, поэтому проверяемая служба
     * принимает ее за результат настоящего запроса.
     */
    private record Open(Long itemId, Status status, LocalDateTime plannedEnd) implements RentalRepository.OpenRental {
        @Override
        public Long getItemId() {
            return itemId;
        }

        @Override
        public Status getStatus() {
            return status;
        }

        @Override
        public LocalDateTime getPlannedEnd() {
            return plannedEnd;
        }
    }

    /**
     * Достает единственный платеж, который проверяемая служба передала в хранилище, и возвращает его для проверки.
     *
     * @return сохраненный службой платеж
     */
    private Payment savedPayment() {
        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        return captor.getValue();
    }

    /**
     * Сверяет платеж с ожидаемыми арендой, суммой, видом и временем платежа.
     *
     * @param payment проверяемый платеж
     * @param rental аренда, к которой должен относиться платеж
     * @param amount ожидаемая сумма платежа строкой
     * @param kind ожидаемый вид платежа
     * @param paidAt ожидаемое время платежа
     */
    private void assertPayment(Payment payment, Rental rental, String amount, Payment.Kind kind, LocalDateTime paidAt) {
        assertSame(rental, payment.getRental());
        assertEquals(new BigDecimal(amount), payment.getAmount());
        assertEquals(kind, payment.getKind());
        assertEquals(paidAt, payment.getPaidAt());
    }

    /** Группа тестов «расчет стоимости и штрафов по формулам». */
    // ------------------------------------------------------------------ формулы

    @Nested
    @DisplayName("расчет стоимости и штрафов по формулам")
    class Estimates {

        private final Tariff tariff = tariff(1L, ski, "200.00", "1000.00");

        /** Один час стоит цену часа. */
        @Test
        @DisplayName("один час стоит цену часа")
        void hour() {
            assertEstimate(RentalService.estimate(tariff, NOW, NOW.plusHours(1)),
                    0, 1, "200.00", false, "200.00", "200.00");
        }

        /** Каждый начатый час остатка считается целиком. */
        @Test
        @DisplayName("каждый начатый час остатка считается целиком")
        void startedHour() {
            assertEstimate(RentalService.estimate(tariff, NOW, NOW.plusHours(2).plusSeconds(1)),
                    0, 2, "400.00", false, "400.00", "400.00");
        }

        /** Остаток не дороже полных суток: 23 часа 59 минут стоят цену суток. */
        @Test
        @DisplayName("остаток не дороже полных суток: 23 часа 59 минут стоят цену суток")
        void restNotMoreThanDay() {
            assertEstimate(RentalService.estimate(tariff, NOW, NOW.plusDays(1).minusMinutes(1)),
                    0, 24, "1000.00", true, "4800.00", "1000.00");
        }

        /** Ровно сутки стоят цену суток, остатка нет. */
        @Test
        @DisplayName("ровно сутки стоят цену суток, остатка нет")
        void wholeDay() {
            assertEstimate(RentalService.estimate(tariff, NOW, NOW.plusDays(1)),
                    1, 0, "0.00", false, "0.00", "1000.00");
        }

        /** Сутки и остаток складываются. */
        @Test
        @DisplayName("сутки и остаток складываются")
        void dayAndRest() {
            assertEstimate(RentalService.estimate(tariff, NOW, NOW.plusDays(1).plusMinutes(30)),
                    1, 1, "200.00", false, "200.00", "1200.00");
        }

        /** Несколько суток и остаток с ценой суток. */
        @Test
        @DisplayName("несколько суток и остаток с ценой суток")
        void severalDays() {
            assertEstimate(RentalService.estimate(tariff, NOW,
                            NOW.plusDays(2).plusHours(13).plusMinutes(59).plusSeconds(59)),
                    2, 14, "1000.00", true, "2800.00", "3000.00");
        }

        /** Окончание раньше начала или совпадает с ним дает нулевую стоимость. */
        @Test
        @DisplayName("окончание раньше начала или совпадает с ним дает нулевую стоимость")
        void wrongOrder() {
            assertEstimate(RentalService.estimate(tariff, NOW, NOW.minusHours(1)), 0, 0, "0.00", false, "0.00", "0.00");
            assertEstimate(RentalService.estimate(tariff, NOW, NOW), 0, 0, "0.00", false, "0.00", "0.00");
        }

        /** Цены округляются до копеек по правилам арифметики. */
        @Test
        @DisplayName("цены округляются до копеек по правилам арифметики")
        void rounding() {
            Tariff odd = tariff(2L, ski, "10.005", "100.004");
            assertEstimate(RentalService.estimate(odd, NOW, NOW.plusHours(1)), 0, 1, "10.01", false, "10.01", "10.01");
            Tariff small = tariff(3L, ski, "10.004", "100.004");
            assertEstimate(RentalService.estimate(small, NOW, NOW.plusHours(1)), 0, 1, "10.00", false, "10.00", "10.00");
        }

        /** В расчет передаются цены тарифа. */
        @Test
        @DisplayName("в расчет передаются цены тарифа")
        void passesTariffPrices() {
            RentalService.Estimate estimate = RentalService.estimate(tariff, NOW, NOW.plusHours(1));
            assertEquals(new BigDecimal("200.00"), estimate.pricePerHour());
            assertEquals(new BigDecimal("1000.00"), estimate.pricePerDay());
        }

        /** Стоимость аренды равна итогу расчета. */
        @Test
        @DisplayName("стоимость аренды равна итогу расчета")
        void cost() {
            assertEquals(new BigDecimal("1200.00"),
                    RentalService.calculateCost(tariff, NOW, NOW.plusDays(1).plusMinutes(30)));
        }

        /** Возврат в срок и раньше срока не дает штрафа. */
        @Test
        @DisplayName("возврат в срок и раньше срока не дает штрафа")
        void lateFeeInTerm() {
            LocalDateTime plannedEnd = IN_TWO_HOURS;
            assertEquals(new BigDecimal("0.00"),
                    RentalService.calculateLateFee(new BigDecimal("200.00"), plannedEnd, plannedEnd, K));
            assertEquals(new BigDecimal("0.00"),
                    RentalService.calculateLateFee(new BigDecimal("200.00"), plannedEnd, IN_AN_HOUR, K));
        }

        /** Каждый начатый просроченный час стоит цену часа с коэффициентом. */
        @Test
        @DisplayName("каждый начатый просроченный час стоит цену часа с коэффициентом")
        void lateFeeStartedHours() {
            LocalDateTime plannedEnd = IN_TWO_HOURS;
            BigDecimal price = new BigDecimal("200.00");
            assertEquals(new BigDecimal("300.00"),
                    RentalService.calculateLateFee(price, plannedEnd, plannedEnd.plusMinutes(1), K));
            assertEquals(new BigDecimal("300.00"),
                    RentalService.calculateLateFee(price, plannedEnd, plannedEnd.plusHours(1), K));
            assertEquals(new BigDecimal("600.00"),
                    RentalService.calculateLateFee(price, plannedEnd, plannedEnd.plusMinutes(61), K));
            assertEquals(new BigDecimal("2100.00"),
                    RentalService.calculateLateFee(price, plannedEnd, plannedEnd.plusHours(7), K));
        }

        /** Штраф округляется до копеек. */
        @Test
        @DisplayName("штраф округляется до копеек")
        void lateFeeRounding() {
            assertEquals(new BigDecimal("299.99"), RentalService.calculateLateFee(
                    new BigDecimal("199.99"), IN_TWO_HOURS, IN_TWO_HOURS.plusMinutes(30), K));
            assertEquals(new BigDecimal("150.15"), RentalService.calculateLateFee(
                    new BigDecimal("100.10"), IN_TWO_HOURS, IN_TWO_HOURS.plusMinutes(1), K));
            assertEquals(new BigDecimal("400.00"), RentalService.calculateLateFee(
                    new BigDecimal("200.00"), IN_TWO_HOURS, IN_TWO_HOURS.plusHours(2), BigDecimal.ONE));
        }
    }

    /** Группа тестов «чтение аренд». */
    // ------------------------------------------------------------------ чтение

    @Nested
    @DisplayName("чтение аренд")
    class Reading {

        /** Общий список передает фильтры в хранилище. */
        @Test
        @DisplayName("общий список передает фильтры в хранилище")
        void search() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, TOMORROW, Status.BOOKED);
            PageImpl<Rental> page = new PageImpl<>(List.of(r), FIRST_PAGE, 1);
            when(rentalRepository.search(5L, Status.BOOKED, "%лыж%", FIRST_PAGE)).thenReturn(page);

            assertSame(page, service.search(5L, Status.BOOKED, " лыж ", FIRST_PAGE));
        }

        /** Пустой поиск не превращается в фильтр. */
        @Test
        @DisplayName("пустой поиск не превращается в фильтр")
        void searchWithoutText() {
            PageImpl<Rental> page = new PageImpl<>(List.of(), FIRST_PAGE, 0);
            when(rentalRepository.search(null, null, null, FIRST_PAGE)).thenReturn(page);
            assertSame(page, service.search(null, null, "   ", FIRST_PAGE));
        }

        /** Номер страницы за пределами списка заменяется последней страницей. */
        @Test
        @DisplayName("номер страницы за пределами списка заменяется последней страницей")
        void searchBeyondLastPage() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, TOMORROW, Status.BOOKED);
            Pageable beyond = PageRequest.of(4, ListParams.PAGE_SIZE);
            when(rentalRepository.search(5L, null, null, beyond)).thenReturn(new PageImpl<>(List.of(), beyond, 1));
            PageImpl<Rental> last = new PageImpl<>(List.of(r), FIRST_PAGE, 1);
            when(rentalRepository.search(5L, null, null, FIRST_PAGE)).thenReturn(last);

            assertSame(last, service.search(5L, null, "", beyond));
        }

        /** История клиента ограничена его карточкой. */
        @Test
        @DisplayName("история клиента ограничена его карточкой")
        void searchOwn() {
            PageImpl<Rental> page = new PageImpl<>(List.of(), FIRST_PAGE, 0);
            when(rentalRepository.search(5L, Status.ACTIVE, "%salomon%", FIRST_PAGE)).thenReturn(page);

            assertSame(page, service.searchOwn("client", Status.ACTIVE, "salomon", FIRST_PAGE));
            verify(userService).getCurrent("client");
        }

        /** У пользователя без карточки клиента нет истории аренд. */
        @Test
        @DisplayName("у пользователя без карточки клиента нет истории аренд")
        void searchOwnWithoutCustomer() {
            when(userService.getCurrent("client")).thenReturn(user(4L, "client", clientRole, null));
            PageImpl<Rental> page = new PageImpl<>(List.of(), FIRST_PAGE, 0);
            when(rentalRepository.search(-1L, null, null, FIRST_PAGE)).thenReturn(page);

            assertSame(page, service.searchOwn("client", null, null, FIRST_PAGE));
        }

        /** Клиент открывает только свою аренду, сотрудник — любую. */
        @Test
        @DisplayName("клиент открывает только свою аренду, сотрудник — любую")
        void get() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, TOMORROW, Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));

            assertSame(r, service.get(7L, "client"));
            assertSame(r, service.get(7L, "staff"));
        }

        /** Чужая аренда клиенту недоступна. */
        @Test
        @DisplayName("чужая аренда клиенту недоступна")
        void getForeign() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, TOMORROW, Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            when(userService.getCurrent("client2")).thenReturn(
                    user(4L, "client2", clientRole, customer(6L, "Петрова Анна Владимировна")));

            AccessDeniedException ex = assertThrows(AccessDeniedException.class, () -> service.get(7L, "client2"));
            assertEquals("Доступ к чужой аренде закрыт", ex.getMessage());
        }

        /** У пользователя без карточки чужие аренды тоже недоступны. */
        @Test
        @DisplayName("у пользователя без карточки чужие аренды тоже недоступны")
        void getWithoutCustomer() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, TOMORROW, Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            when(userService.getCurrent("client2")).thenReturn(user(4L, "client2", clientRole, null));

            assertThrows(AccessDeniedException.class, () -> service.get(7L, "client2"));
        }

        /** Несуществующая аренда не найдена. */
        @Test
        @DisplayName("несуществующая аренда не найдена")
        void getUnknown() {
            notFound("Аренда не найдена", () -> service.get(99L, "client"));
        }

        /** Для страницы приема нужна выданная аренда. */
        @Test
        @DisplayName("для страницы приема нужна выданная аренда")
        void getActive() {
            Rental active = rental(7L, ivanov, skiSalomon, NOW, IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(active));
            assertSame(active, service.getActive(7L));
            active.setStatus(Status.RETURNED);
            refused("Принять можно только выданный инвентарь", () -> service.getActive(7L));
            active.setStatus(Status.BOOKED);
            refused("Принять можно только выданный инвентарь", () -> service.getActive(7L));
            active.setStatus(Status.EXPIRED);
            refused("Принять можно только выданный инвентарь", () -> service.getActive(7L));
            notFound("Аренда не найдена", () -> service.getActive(99L));
        }

        /** Текущее время возвращается без секунд. */
        @Test
        @DisplayName("текущее время возвращается без секунд")
        void currentTime() {
            clock.set(NOW.plusSeconds(45));
            assertEquals(NOW, service.currentTime());
        }

        /** Платежи группируются по арендам в порядке записи. */
        @Test
        @DisplayName("платежи группируются по арендам в порядке записи")
        void paymentsOf() {
            Rental first = rental(1L, ivanov, skiSalomon, NOW, IN_TWO_HOURS, Status.RETURNED);
            Rental second = rental(2L, ivanov, skiFischer, NOW, IN_TWO_HOURS, Status.RETURNED);
            Payment rent = payment(11L, first, "200.00", Payment.Kind.RENT);
            Payment late = payment(12L, first, "300.00", Payment.Kind.LATE_FEE);
            Payment another = payment(13L, second, "400.00", Payment.Kind.RENT);
            when(paymentRepository.findByRentalIdInOrderByIdAsc(List.of(1L, 2L)))
                    .thenReturn(List.of(rent, late, another));

            Map<Long, List<Payment>> payments = service.paymentsOf(List.of(1L, 2L));
            assertEquals(Map.of(1L, List.of(rent, late), 2L, List.of(another)), payments);
        }

        /** Пустой список аренд не вызывает запрос к платежам. */
        @Test
        @DisplayName("пустой список аренд не вызывает запрос к платежам")
        void paymentsOfNothing() {
            assertTrue(service.paymentsOf(List.of()).isEmpty());
            verify(paymentRepository, never()).findByRentalIdInOrderByIdAsc(any());
        }

        /** Отметки о занятости различают выданный, просроченный и забронированный инвентарь. */
        @Test
        @DisplayName("отметки о занятости различают выданный, просроченный и забронированный инвентарь")
        void busyNotes() {
            when(rentalRepository.findOpenByItemIds(List.of(101L, 102L), OPEN)).thenReturn(List.of(
                    new Open(101L, Status.ACTIVE, IN_TWO_HOURS),
                    new Open(101L, Status.BOOKED, NOW.plusDays(1)),
                    new Open(102L, Status.ACTIVE, NOW)));

            assertEquals(Map.of(
                            101L, "выдана до 10.12.2026 12:00, забронирована до 11.12.2026 10:00",
                            102L, "не возвращена, срок был 10.12.2026 10:00"),
                    service.busyNotes(List.of(101L, 102L)));
        }

        /** Свободный инвентарь не получает отметки. */
        @Test
        @DisplayName("свободный инвентарь не получает отметки")
        void busyNotesOfFreeItems() {
            when(rentalRepository.findOpenByItemIds(List.of(103L), OPEN)).thenReturn(List.of());
            assertTrue(service.busyNotes(List.of(103L)).isEmpty());
        }

        /** Пустой список единиц не вызывает запрос к арендам. */
        @Test
        @DisplayName("пустой список единиц не вызывает запрос к арендам")
        void busyNotesOfNothing() {
            assertTrue(service.busyNotes(List.of()).isEmpty());
            verify(rentalRepository, never()).findOpenByItemIds(any(), any());
        }

        /** Число открытых броней клиента. */
        @Test
        @DisplayName("число открытых броней клиента")
        void openBookings() {
            assertEquals(0, service.openBookings(null));
            verify(rentalRepository, never()).countByCustomerIdAndStatus(any(), any());
            when(rentalRepository.countByCustomerIdAndStatus(5L, Status.BOOKED)).thenReturn(3L);
            assertEquals(3, service.openBookings(5L));
        }

        /** Лимит броней и горизонт бронирования берутся из настроек. */
        @Test
        @DisplayName("лимит броней и горизонт бронирования берутся из настроек")
        void limits() {
            assertEquals(MAX_BOOKINGS, service.maxOpenBookings());
            assertEquals(HORIZON_MONTHS, service.bookingHorizonMonths());
            assertEquals(LocalDateTime.of(2027, 2, 10, 10, 0), service.bookingHorizon());
        }

        /** Настройки могут задавать другие лимиты. */
        @Test
        @DisplayName("настройки могут задавать другие лимиты")
        void customLimits() {
            RentalService custom = new RentalService(rentalRepository, paymentRepository, tariffRepository,
                    inventoryItemRepository, customerRepository, userService, new AppTime(clock),
                    K, 2, 1);
            assertEquals(2, custom.maxOpenBookings());
            assertEquals(1, custom.bookingHorizonMonths());
            assertEquals(NOW.plusMonths(1), custom.bookingHorizon());
        }

        /** Закрытие истекших броней поручается хранилищу с текущим временем. */
        @Test
        @DisplayName("закрытие истекших броней поручается хранилищу с текущим временем")
        void expireOverdue() {
            when(rentalRepository.expireOverdue(Status.BOOKED, Status.EXPIRED, NOW)).thenReturn(2);
            assertEquals(2, service.expireOverdue());
        }
    }

    /** Группа тестов «предварительный расчет». */
    // ------------------------------------------------------------------ предварительный расчет

    @Nested
    @DisplayName("предварительный расчет")
    class Preview {

        /** Свободная единица: возвращается стоимость без сохранения. */
        @Test
        @DisplayName("свободная единица: возвращается стоимость без сохранения")
        void estimate() {
            RentalService.Estimate estimate = service.preview(101L, IN_AN_HOUR, IN_TWO_HOURS, null, "client");
            assertEquals(new BigDecimal("200.00"), estimate.total());
            verify(rentalRepository).countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, IN_TWO_HOURS, null);
            verify(rentalRepository, never()).save(any());
        }

        /** Начало аренды может немного опережать текущее время. */
        @Test
        @DisplayName("начало аренды может немного опережать текущее время")
        void startTolerance() {
            clock.set(NOW.plusSeconds(30));
            assertEquals(new BigDecimal("200.00"),
                    service.preview(101L, NOW.minusMinutes(15), NOW.minusMinutes(14), null, "client").total());
            refused("Дата и время начала аренды не могут быть раньше текущего времени",
                    () -> service.preview(101L, NOW.minusMinutes(16), NOW.plusMinutes(1), null, "client"));
        }

        /** Аренду нельзя оформить задним числом. */
        @Test
        @DisplayName("аренду нельзя оформить задним числом")
        void startInPast() {
            refused("Дата и время начала аренды не могут быть раньше текущего времени",
                    () -> service.preview(101L, NOW.minusHours(2), IN_TWO_HOURS, null, "client"));
        }

        /** Даты должны быть заданы. */
        @Test
        @DisplayName("даты должны быть заданы")
        void datesRequired() {
            refused("Укажите дату и время начала и окончания аренды",
                    () -> service.preview(101L, null, IN_TWO_HOURS, null, "client"));
            refused("Укажите дату и время начала и окончания аренды",
                    () -> service.preview(101L, IN_AN_HOUR, null, null, "client"));
        }

        /** Окончание должно быть позже начала. */
        @Test
        @DisplayName("окончание должно быть позже начала")
        void endAfterStart() {
            refused("Окончание аренды должно быть позже начала",
                    () -> service.preview(101L, IN_TWO_HOURS, IN_AN_HOUR, null, "client"));
            refused("Окончание аренды должно быть позже начала",
                    () -> service.preview(101L, IN_AN_HOUR, IN_AN_HOUR, null, "client"));
        }

        /** Срок аренды не длиннее 30 суток. */
        @Test
        @DisplayName("срок аренды не длиннее 30 суток")
        void maxLength() {
            refused("Срок аренды не может превышать 30 суток",
                    () -> service.preview(101L, IN_AN_HOUR, NOW.plusDays(30).plusHours(1).plusMinutes(1), null,
                            "client"));
            assertEquals(new BigDecimal("30000.00"),
                    service.preview(101L, IN_AN_HOUR, NOW.plusDays(30).plusHours(1), null, "client").total());
        }

        /** Начало не дальше горизонта бронирования. */
        @Test
        @DisplayName("начало не дальше горизонта бронирования")
        void horizon() {
            refused("Бронировать можно не позднее чем за 2 месяца, то есть с начала не позже 10.02.2027 10:00",
                    () -> service.preview(101L, LocalDateTime.of(2027, 2, 10, 10, 1),
                            LocalDateTime.of(2027, 2, 10, 11, 0), null, "client"));
            assertEquals(new BigDecimal("1000.00"),
                    service.preview(101L, LocalDateTime.of(2027, 2, 10, 10, 0),
                            LocalDateTime.of(2027, 2, 11, 10, 0), null, "client").total());
        }

        /** Неизвестная единица не найдена. */
        @Test
        @DisplayName("неизвестная единица не найдена")
        void unknownItem() {
            notFound("Единица инвентаря не найдена", () -> service.preview(999L, IN_AN_HOUR, IN_TWO_HOURS, null, "client"));
        }

        /** Инвентарь в ремонте или списанный не выдается. */
        @Test
        @DisplayName("инвентарь в ремонте или списанный не выдается")
        void unavailableItem() {
            skiFischer.setStatus(InventoryItem.Status.IN_REPAIR);
            notAvailable("«Горные лыжи Fischer» сейчас не выдается: статус «В ремонте»",
                    () -> service.preview(102L, IN_AN_HOUR, IN_TWO_HOURS, null, "client"));
            skiFischer.setStatus(InventoryItem.Status.WRITTEN_OFF);
            notAvailable("«Горные лыжи Fischer» сейчас не выдается: статус «Списана»",
                    () -> service.preview(102L, IN_AN_HOUR, IN_TWO_HOURS, null, "client"));
        }

        /** Занятая на срок единица отклоняется с указанием срока. */
        @Test
        @DisplayName("занятая на срок единица отклоняется с указанием срока")
        void occupiedItem() {
            when(rentalRepository.countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, IN_TWO_HOURS, null))
                    .thenReturn(1L);
            notAvailable("«Горные лыжи Salomon» уже занята на выбранный срок (с 10.12.2026 11:00 по 10.12.2026 12:00)."
                            + " Выберите другие даты",
                    () -> service.preview(101L, IN_AN_HOUR, IN_TWO_HOURS, null, "client"));
        }

        /** Без тарифа у категории стоимость не считается. */
        @Test
        @DisplayName("без тарифа у категории стоимость не считается")
        void noTariff() {
            when(tariffRepository.findByCategoryId(1L)).thenReturn(Optional.empty());
            refused("У категории инвентаря не задан тариф",
                    () -> service.preview(101L, IN_AN_HOUR, IN_TWO_HOURS, null, "client"));
        }

        /** При изменении брони сама бронь не мешает пересчету. */
        @Test
        @DisplayName("при изменении брони сама бронь не мешает пересчету")
        void editOwn() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_TWO_HOURS, NOW.plusHours(4), Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));

            LocalDateTime start = NOW.plusHours(3);
            LocalDateTime end = NOW.plusHours(5);
            assertEquals(new BigDecimal("400.00"), service.preview(101L, start, end, 7L, "client").total());
            verify(rentalRepository).countOverlapping(101L, OPEN, Status.ACTIVE, start, end, 7L);
        }

        /** Менять и пересчитывать можно только бронь. */
        @Test
        @DisplayName("менять и пересчитывать можно только бронь")
        void editOnlyBooking() {
            Rental r = rental(7L, ivanov, skiSalomon, NOW, IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            refused("Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять",
                    () -> service.preview(101L, IN_AN_HOUR, IN_TWO_HOURS, 7L, "client"));
        }

        /** Истекшую бронь пересчитывать можно. */
        @Test
        @DisplayName("истекшую бронь пересчитывать можно")
        void editExpired() {
            Rental r = rental(7L, ivanov, skiSalomon, NOW.minusHours(3), NOW.minusHours(1), Status.EXPIRED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            assertEquals(new BigDecimal("200.00"),
                    service.preview(101L, IN_AN_HOUR, IN_TWO_HOURS, 7L, "client").total());
        }

        /** Чужую бронь клиент пересчитать не может. */
        @Test
        @DisplayName("чужую бронь клиент пересчитать не может")
        void editForeign() {
            Rental r = rental(7L, customer(6L, "Петрова Анна Владимировна"), skiSalomon, IN_TWO_HOURS,
                    NOW.plusHours(4), Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            when(userService.getCurrent("client2")).thenReturn(user(4L, "client2", clientRole, ivanov));
            assertThrows(AccessDeniedException.class,
                    () -> service.preview(101L, IN_TWO_HOURS, NOW.plusHours(4), 7L, "client2"));
        }

        /** Не начавшуюся бронь нельзя перенести на прошедшее время. */
        @Test
        @DisplayName("не начавшуюся бронь нельзя перенести на прошедшее время")
        void editStartInPast() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_TWO_HOURS, NOW.plusHours(4), Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            refused("Начало брони, которая еще не началась, не может быть раньше текущего времени",
                    () -> service.preview(101L, NOW.minusSeconds(1), IN_TWO_HOURS, 7L, "client"));
            assertEquals(new BigDecimal("200.00"),
                    service.preview(101L, NOW, IN_AN_HOUR, 7L, "client").total());
        }

        /** Окончание изменяемой брони должно быть в будущем. */
        @Test
        @DisplayName("окончание изменяемой брони должно быть в будущем")
        void editEndInFuture() {
            Rental r = rental(7L, ivanov, skiSalomon, NOW.minusHours(3), NOW.minusHours(1), Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            refused("Окончание брони должно быть позже текущего времени",
                    () -> service.preview(101L, NOW.minusHours(1), NOW, 7L, "client"));
            // начавшуюся бронь можно оставить с прошедшим началом
            assertEquals(new BigDecimal("400.00"),
                    service.preview(101L, NOW.minusHours(1), IN_AN_HOUR, 7L, "client").total());
        }

        /** При изменении действуют те же пределы срока. */
        @Test
        @DisplayName("при изменении действуют те же пределы срока")
        void editLimits() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_TWO_HOURS, NOW.plusHours(4), Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            refused("Окончание аренды должно быть позже начала",
                    () -> service.preview(101L, IN_TWO_HOURS, IN_AN_HOUR, 7L, "client"));
            refused("Срок аренды не может превышать 30 суток",
                    () -> service.preview(101L, IN_TWO_HOURS, NOW.plusDays(31), 7L, "client"));
            refused("Бронировать можно не позднее чем за 2 месяца, то есть с начала не позже 10.02.2027 10:00",
                    () -> service.preview(101L, LocalDateTime.of(2027, 2, 10, 10, 1),
                            LocalDateTime.of(2027, 2, 10, 11, 0), 7L, "client"));
            refused("Укажите дату и время начала и окончания аренды",
                    () -> service.preview(101L, null, null, 7L, "client"));
        }

        /** При изменении занятость проверяется без учета самой брони, но инвентарь должен быть доступен. */
        @Test
        @DisplayName("при изменении занятость проверяется без учета самой брони, но инвентарь должен быть доступен")
        void editAvailability() {
            Rental r = rental(7L, ivanov, skiSalomon, IN_TWO_HOURS, NOW.plusHours(4), Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(r));
            when(rentalRepository.countOverlapping(101L, OPEN, Status.ACTIVE, IN_TWO_HOURS, NOW.plusHours(4), 7L))
                    .thenReturn(1L);
            notAvailable("«Горные лыжи Salomon» уже занята на выбранный срок (с 10.12.2026 12:00 по 10.12.2026 14:00)."
                            + " Выберите другие даты",
                    () -> service.preview(101L, IN_TWO_HOURS, NOW.plusHours(4), 7L, "client"));

            skiFischer.setStatus(InventoryItem.Status.IN_REPAIR);
            notAvailable("«Горные лыжи Fischer» сейчас не выдается: статус «В ремонте»",
                    () -> service.preview(102L, IN_TWO_HOURS, NOW.plusHours(4), 7L, "client"));
        }
    }

    /** Группа тестов «бронирование и оформление». */
    // ------------------------------------------------------------------ бронирование и оформление

    @Nested
    @DisplayName("бронирование и оформление")
    class Booking {

        /** Бронь клиента сохраняется со статусом «Забронирована» и без платежа. */
        @Test
        @DisplayName("бронь клиента сохраняется со статусом «Забронирована» и без платежа")
        void book() {
            Rental rental = service.book(101L, IN_AN_HOUR, TOMORROW, "client");

            assertSame(ivanov, rental.getCustomer());
            assertSame(skiSalomon, rental.getItem());
            assertEquals(IN_AN_HOUR, rental.getStartTime());
            assertEquals(TOMORROW, rental.getPlannedEnd());
            assertEquals(Status.BOOKED, rental.getStatus());
            assertEquals(new BigDecimal("1000.00"), rental.getTotalCost());
            assertNull(rental.getStaffUser());
            verify(rentalRepository).countByCustomerIdAndStatus(5L, Status.BOOKED);
            verify(rentalRepository).countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, TOMORROW, null);
            verify(paymentRepository, never()).save(any());
        }

        /** У пользователя без карточки клиента бронь не оформляется. */
        @Test
        @DisplayName("у пользователя без карточки клиента бронь не оформляется")
        void bookWithoutCustomer() {
            when(userService.getCurrent("client")).thenReturn(user(3L, "client", clientRole, null));
            refused("У учетной записи нет карточки клиента, обратитесь к сотруднику пункта",
                    () -> service.book(101L, IN_AN_HOUR, IN_TWO_HOURS, "client"));
            verify(rentalRepository, never()).save(any());
        }

        /** Бронь невозможна, когда лимит открытых броней исчерпан. */
        @Test
        @DisplayName("бронь невозможна, когда лимит открытых броней исчерпан")
        void bookingLimit() {
            when(rentalRepository.countByCustomerIdAndStatus(5L, Status.BOOKED)).thenReturn(5L);
            refused("У клиента «Иванов Пётр Сергеевич» уже 5 открытых броней, это максимум."
                            + " Дождитесь выдачи или отмените одну из броней",
                    () -> service.book(101L, IN_AN_HOUR, IN_TWO_HOURS, "client"));
            verify(rentalRepository, never()).save(any());
        }

        /** Лимит не превышен — бронь оформляется. */
        @Test
        @DisplayName("лимит не превышен — бронь оформляется")
        void belowBookingLimit() {
            when(rentalRepository.countByCustomerIdAndStatus(5L, Status.BOOKED)).thenReturn(4L);
            assertEquals(Status.BOOKED, service.book(101L, IN_AN_HOUR, IN_TWO_HOURS, "client").getStatus());
        }

        /** Занятая единица не бронируется. */
        @Test
        @DisplayName("занятая единица не бронируется")
        void occupiedItem() {
            when(rentalRepository.countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, IN_TWO_HOURS, null))
                    .thenReturn(2L);
            notAvailable("«Горные лыжи Salomon» уже занята на выбранный срок (с 10.12.2026 11:00 по 10.12.2026 12:00)."
                            + " Выберите другие даты",
                    () -> service.book(101L, IN_AN_HOUR, IN_TWO_HOURS, "client"));
            verify(rentalRepository, never()).save(any());
        }

        /** Недоступная и неизвестная единица не бронируются. */
        @Test
        @DisplayName("недоступная и неизвестная единица не бронируются")
        void unavailableItem() {
            skiFischer.setStatus(InventoryItem.Status.WRITTEN_OFF);
            notAvailable("«Горные лыжи Fischer» сейчас не выдается: статус «Списана»",
                    () -> service.book(102L, IN_AN_HOUR, IN_TWO_HOURS, "client"));
            notFound("Единица инвентаря не найдена",
                    () -> service.book(999L, IN_AN_HOUR, IN_TWO_HOURS, "client"));
            verify(rentalRepository, never()).save(any());
        }

        /** Неверный срок брони не сохраняется. */
        @Test
        @DisplayName("неверный срок брони не сохраняется")
        void wrongTerm() {
            refused("Окончание аренды должно быть позже начала",
                    () -> service.book(101L, IN_TWO_HOURS, IN_AN_HOUR, "client"));
            refused("Дата и время начала аренды не могут быть раньше текущего времени",
                    () -> service.book(101L, NOW.minusHours(5), IN_TWO_HOURS, "client"));
            verify(rentalRepository, never()).save(any());
        }

        /** Сотрудник оформляет аренду с выдачей сразу и платежом. */
        @Test
        @DisplayName("сотрудник оформляет аренду с выдачей сразу и платежом")
        void createIssuedNow() {
            when(customerRepository.findById(5L)).thenReturn(Optional.of(ivanov));

            Rental rental = service.create(5L, 101L, NOW, NOW.plusHours(5), "staff");

            assertEquals(Status.ACTIVE, rental.getStatus());
            assertSame(staff, rental.getStaffUser());
            assertEquals(new BigDecimal("1000.00"), rental.getTotalCost());
            assertPayment(savedPayment(), rental, "1000.00", Payment.Kind.RENT, NOW);
            verify(rentalRepository, never()).countByCustomerIdAndStatus(any(), any());
        }

        /** Сотрудник оформляет бронь на будущее время. */
        @Test
        @DisplayName("сотрудник оформляет бронь на будущее время")
        void createFutureBooking() {
            when(customerRepository.findById(5L)).thenReturn(Optional.of(ivanov));

            Rental rental = service.create(5L, 101L, IN_AN_HOUR, TOMORROW, "staff");

            assertEquals(Status.BOOKED, rental.getStatus());
            assertNull(rental.getStaffUser());
            verify(rentalRepository).countByCustomerIdAndStatus(5L, Status.BOOKED);
            verify(paymentRepository, never()).save(any());
        }

        /** Клиент должен существовать и не быть удаленным. */
        @Test
        @DisplayName("клиент должен существовать и не быть удаленным")
        void createChecksCustomer() {
            notFound("Клиент не найден", () -> service.create(6L, 101L, IN_AN_HOUR, IN_TWO_HOURS, "staff"));
            ivanov.setDeleted(true);
            when(customerRepository.findById(5L)).thenReturn(Optional.of(ivanov));
            refused("Карточка клиента удалена. Восстановите ее, чтобы оформить аренду",
                    () -> service.create(5L, 101L, IN_AN_HOUR, IN_TWO_HOURS, "staff"));
            verify(rentalRepository, never()).save(any());
        }

        /** Оформление невозможно, если занят единственный инвентарь или нет тарифа. */
        @Test
        @DisplayName("оформление невозможно, если занят единственный инвентарь или нет тарифа")
        void createRefused() {
            when(customerRepository.findById(5L)).thenReturn(Optional.of(ivanov));
            when(rentalRepository.countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, IN_TWO_HOURS, null))
                    .thenReturn(1L);
            notAvailable("«Горные лыжи Salomon» уже занята на выбранный срок (с 10.12.2026 11:00 по 10.12.2026 12:00)."
                            + " Выберите другие даты",
                    () -> service.create(5L, 101L, IN_AN_HOUR, IN_TWO_HOURS, "staff"));

            when(rentalRepository.countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, IN_TWO_HOURS, null))
                    .thenReturn(0L);
            when(tariffRepository.findByCategoryId(1L)).thenReturn(Optional.empty());
            refused("У категории инвентаря не задан тариф",
                    () -> service.create(5L, 101L, IN_AN_HOUR, IN_TWO_HOURS, "staff"));
            verify(rentalRepository, never()).save(any());
        }

        /** Бронь от имени пункта подчиняется лимиту открытых броней. */
        @Test
        @DisplayName("бронь от имени пункта подчиняется лимиту открытых броней")
        void createBookingLimit() {
            when(customerRepository.findById(5L)).thenReturn(Optional.of(ivanov));
            when(rentalRepository.countByCustomerIdAndStatus(5L, Status.BOOKED)).thenReturn((long) MAX_BOOKINGS);
            refused("У клиента «Иванов Пётр Сергеевич» уже 5 открытых броней, это максимум."
                            + " Дождитесь выдачи или отмените одну из броней",
                    () -> service.create(5L, 101L, IN_AN_HOUR, IN_TWO_HOURS, "staff"));
        }
    }

    /** Группа тестов «изменение и отмена брони». */
    // ------------------------------------------------------------------ изменение и отмена

    @Nested
    @DisplayName("изменение и отмена брони")
    class Editing {

        private final LocalDateTime end = NOW.plusHours(4);
        private Rental booking;

        /**
         * Готовит перед каждым тестом группы бронь клиента Иванова на единицу SKI-001 сроком от «сейчас + 2 часа» до
         * «сейчас + 4 часа» и учит заглушку хранилища находить ее по номеру 7.
         */
        @BeforeEach
        void booking() {
            booking = rental(7L, ivanov, skiSalomon, IN_TWO_HOURS, end, Status.BOOKED);
            when(rentalRepository.findById(7L)).thenReturn(Optional.of(booking));
        }

        /** Бронь можно отменить. */
        @Test
        @DisplayName("бронь можно отменить")
        void delete() {
            service.delete(7L, "client");
            verify(rentalRepository).delete(booking);
        }

        /** Выданную аренду нельзя изменить или отменить. */
        @Test
        @DisplayName("выданную аренду нельзя изменить или отменить")
        void onlyBooking() {
            booking.setStatus(Status.ACTIVE);
            refused("Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять",
                    () -> service.update(7L, 101L, IN_TWO_HOURS, end, "client"));
            refused("Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять",
                    () -> service.delete(7L, "client"));
            booking.setStatus(Status.RETURNED);
            refused("Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять",
                    () -> service.delete(7L, "client"));
            verify(rentalRepository, never()).delete(any());
        }

        /** Если срок и единица не изменились, сохранять нечего. */
        @Test
        @DisplayName("если срок и единица не изменились, сохранять нечего")
        void unchanged() {
            assertFalse(service.update(7L, 101L, IN_TWO_HOURS, end, "client"));
            assertEquals(BigDecimal.ZERO, booking.getTotalCost());
            assertEquals(Status.BOOKED, booking.getStatus());
            verify(rentalRepository).countOverlapping(101L, OPEN, Status.ACTIVE, IN_TWO_HOURS, end, 7L);
        }

        /** Новый срок брони сохраняется, стоимость пересчитывается. */
        @Test
        @DisplayName("новый срок брони сохраняется, стоимость пересчитывается")
        void newTerm() {
            LocalDateTime start = NOW.plusHours(3);
            assertTrue(service.update(7L, 101L, start, end, "client"));
            assertEquals(start, booking.getStartTime());
            assertEquals(end, booking.getPlannedEnd());
            assertEquals(new BigDecimal("200.00"), booking.getTotalCost());
            assertEquals(Status.BOOKED, booking.getStatus());
            verify(rentalRepository).countOverlapping(101L, OPEN, Status.ACTIVE, start, end, 7L);
        }

        /** Бронь можно перенести на другую единицу. */
        @Test
        @DisplayName("бронь можно перенести на другую единицу")
        void anotherItem() {
            assertTrue(service.update(7L, 102L, IN_TWO_HOURS, end, "client"));
            assertSame(skiFischer, booking.getItem());
            assertEquals(new BigDecimal("400.00"), booking.getTotalCost());
            verify(rentalRepository).countOverlapping(102L, OPEN, Status.ACTIVE, IN_TWO_HOURS, end, 7L);
        }

        /** Истекшая бронь после изменения снова становится бронью. */
        @Test
        @DisplayName("истекшая бронь после изменения снова становится бронью")
        void expired() {
            booking.setStatus(Status.EXPIRED);
            LocalDateTime start = IN_AN_HOUR;
            assertTrue(service.update(7L, 101L, start, end, "client"));
            assertEquals(Status.BOOKED, booking.getStatus());
            verify(rentalRepository).countByCustomerIdAndStatus(5L, Status.BOOKED);
        }

        /** Истекшая бронь не возрождается без изменений. */
        @Test
        @DisplayName("истекшая бронь не возрождается без изменений")
        void expiredUnchanged() {
            booking.setStatus(Status.EXPIRED);
            assertFalse(service.update(7L, 101L, IN_TWO_HOURS, end, "client"));
            assertEquals(Status.EXPIRED, booking.getStatus());
        }

        /** Истекшую бронь с исчерпанным лимитом не изменить. */
        @Test
        @DisplayName("истекшую бронь с исчерпанным лимитом не изменить")
        void expiredAtLimit() {
            booking.setStatus(Status.EXPIRED);
            when(rentalRepository.countByCustomerIdAndStatus(5L, Status.BOOKED)).thenReturn((long) MAX_BOOKINGS);
            refused("У клиента «Иванов Пётр Сергеевич» уже 5 открытых броней, это максимум."
                            + " Дождитесь выдачи или отмените одну из броней",
                    () -> service.update(7L, 101L, IN_AN_HOUR, end, "client"));
        }

        /** Измененная бронь не должна пересекаться с чужой арендой. */
        @Test
        @DisplayName("измененная бронь не должна пересекаться с чужой арендой")
        void occupied() {
            when(rentalRepository.countOverlapping(101L, OPEN, Status.ACTIVE, IN_AN_HOUR, end, 7L)).thenReturn(1L);
            notAvailable("«Горные лыжи Salomon» уже занята на выбранный срок (с 10.12.2026 11:00 по 10.12.2026 14:00)."
                            + " Выберите другие даты",
                    () -> service.update(7L, 101L, IN_AN_HOUR, end, "client"));
        }

        /** Новая единица должна быть доступна. */
        @Test
        @DisplayName("новая единица должна быть доступна")
        void unavailableItem() {
            skiFischer.setStatus(InventoryItem.Status.IN_REPAIR);
            notAvailable("«Горные лыжи Fischer» сейчас не выдается: статус «В ремонте»",
                    () -> service.update(7L, 102L, IN_TWO_HOURS, end, "client"));
        }

        /** Новый срок брони проверяется по правилам изменения. */
        @Test
        @DisplayName("новый срок брони проверяется по правилам изменения")
        void wrongTerm() {
            refused("Начало брони, которая еще не началась, не может быть раньше текущего времени",
                    () -> service.update(7L, 101L, NOW.minusHours(1), end, "client"));
            refused("Окончание аренды должно быть позже начала",
                    () -> service.update(7L, 101L, end, IN_TWO_HOURS, "client"));
            refused("Срок аренды не может превышать 30 суток",
                    () -> service.update(7L, 101L, IN_TWO_HOURS, NOW.plusDays(30).plusHours(3), "client"));
            refused("Укажите дату и время начала и окончания аренды",
                    () -> service.update(7L, 101L, null, end, "client"));
        }

        /** Окончание начавшейся брони должно быть позже текущего времени. */
        @Test
        @DisplayName("окончание начавшейся брони должно быть позже текущего времени")
        void endNotInPast() {
            booking.setStartTime(NOW.minusHours(1));
            refused("Окончание брони должно быть позже текущего времени",
                    () -> service.update(7L, 101L, NOW.minusHours(1), NOW, "client"));
        }

        /** Чужую бронь клиент не меняет и не отменяет. */
        @Test
        @DisplayName("чужую бронь клиент не меняет и не отменяет")
        void foreign() {
            booking.setCustomer(customer(6L, "Петрова Анна Владимировна"));
            assertThrows(AccessDeniedException.class, () -> service.update(7L, 101L, IN_TWO_HOURS, end, "client"));
            assertThrows(AccessDeniedException.class, () -> service.delete(7L, "client"));
            verify(rentalRepository, never()).delete(any());
        }

        /** Сотрудник меняет любую бронь. */
        @Test
        @DisplayName("сотрудник меняет любую бронь")
        void byStaff() {
            assertTrue(service.update(7L, 101L, NOW.plusHours(3), end, "staff"));
        }
    }

    /** Группа тестов «выдача и прием». */
    // ------------------------------------------------------------------ выдача и прием

    @Nested
    @DisplayName("выдача и прием")
    class IssueAndReturn {

        /** Выдача фиксирует сотрудника, время и платеж. */
        @Test
        @DisplayName("выдача фиксирует сотрудника, время и платеж")
        void issue() {
            Rental booking = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, NOW.plusHours(3), Status.BOOKED);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(booking));

            Rental issued = service.issue(7L, "staff");

            assertSame(booking, issued);
            assertEquals(Status.ACTIVE, issued.getStatus());
            assertSame(staff, issued.getStaffUser());
            assertEquals(NOW, issued.getStartTime());
            assertEquals(NOW.plusHours(3), issued.getPlannedEnd());
            assertEquals(new BigDecimal("600.00"), issued.getTotalCost());
            assertPayment(savedPayment(), issued, "600.00", Payment.Kind.RENT, NOW);
            verify(entityManager).refresh(booking);
        }

        /** Время выдачи округляется до минут. */
        @Test
        @DisplayName("время выдачи округляется до минут")
        void issueRoundsTime() {
            clock.set(NOW.plusMinutes(5).plusSeconds(59));
            Rental booking = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, NOW.plusHours(3), Status.BOOKED);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(booking));

            assertEquals(NOW.plusMinutes(5), service.issue(7L, "staff").getStartTime());
        }

        /** Повторная выдача не нужна, закрытую аренду не выдать. */
        @Test
        @DisplayName("повторная выдача не нужна, закрытую аренду не выдать")
        void issueWrongStatus() {
            Rental rental = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, NOW.plusHours(3), Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Инвентарь уже выдан, повторная выдача не нужна", () -> service.issue(7L, "staff"));
            rental.setStatus(Status.RETURNED);
            refused("Аренда уже закрыта, инвентарь возвращен", () -> service.issue(7L, "staff"));
            verify(paymentRepository, never()).save(any());
        }

        /** Истекшую броню выдать нельзя. */
        @Test
        @DisplayName("истекшую броню выдать нельзя")
        void issueExpired() {
            Rental rental = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, NOW.plusHours(3), Status.EXPIRED);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Срок бронирования истек. Измените срок брони или удалите ее", () -> service.issue(7L, "staff"));
        }

        /** Бронь, срок которой закончился, выдать нельзя. */
        @Test
        @DisplayName("бронь, срок которой закончился, выдать нельзя")
        void issueAfterPlannedEnd() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(2), NOW, Status.BOOKED);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Срок бронирования истек. Измените срок брони или удалите ее", () -> service.issue(7L, "staff"));
            verify(inventoryItemRepository, never()).findByIdForUpdate(anyLong());
        }

        /** Выдать можно только доступную единицу и при наличии тарифа. */
        @Test
        @DisplayName("выдать можно только доступную единицу и при наличии тарифа")
        void issueRefused() {
            Rental rental = rental(7L, ivanov, skiSalomon, IN_AN_HOUR, NOW.plusHours(3), Status.BOOKED);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            skiSalomon.setStatus(InventoryItem.Status.IN_REPAIR);
            notAvailable("«Горные лыжи Salomon» сейчас не выдается: статус «В ремонте»",
                    () -> service.issue(7L, "staff"));
            skiSalomon.setStatus(InventoryItem.Status.AVAILABLE);
            when(tariffRepository.findByCategoryId(1L)).thenReturn(Optional.empty());
            refused("У категории инвентаря не задан тариф", () -> service.issue(7L, "staff"));
            notFound("Аренда не найдена", () -> service.issue(99L, "staff"));
            verify(paymentRepository, never()).save(any());
        }

        /** Прием просроченной аренды начисляет штраф за просрочку. */
        @Test
        @DisplayName("прием просроченной аренды начисляет штраф за просрочку")
        void returnLate() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(2), NOW.minusHours(1), Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));

            Rental returned = service.returnItem(7L, null,
                    InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null);

            assertSame(rental, returned);
            assertEquals(Status.RETURNED, returned.getStatus());
            assertEquals(NOW, returned.getActualEnd());
            assertEquals(InventoryItem.Condition.GOOD, skiSalomon.getCondition());
            assertEquals(InventoryItem.Status.AVAILABLE, skiSalomon.getStatus());
            assertPayment(savedPayment(), rental, "300.00", Payment.Kind.LATE_FEE, NOW);
            verify(entityManager).refresh(rental);
        }

        /** Прием в срок не начисляет штраф, но сохраняет штраф за повреждение. */
        @Test
        @DisplayName("прием в срок не начисляет штраф, но сохраняет штраф за повреждение")
        void returnInTerm() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(1), IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));

            assertEquals(Status.RETURNED, service.returnItem(7L, NOW,
                    InventoryItem.Condition.WORN, InventoryItem.Status.IN_REPAIR, new BigDecimal("1500.50"))
                    .getStatus());

            ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
            verify(paymentRepository).save(captor.capture());
            assertPayment(captor.getValue(), rental, "1500.50", Payment.Kind.DAMAGE_FEE, NOW);
            assertEquals(InventoryItem.Condition.WORN, skiSalomon.getCondition());
            assertEquals(InventoryItem.Status.IN_REPAIR, skiSalomon.getStatus());
        }

        /** Возврат в срок без штрафов не создает платежей. */
        @Test
        @DisplayName("возврат в срок без штрафов не создает платежей")
        void returnWithoutFees() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(1), IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            assertEquals(NOW.minusMinutes(30),
                    service.returnItem(7L, NOW.minusMinutes(30), InventoryItem.Condition.GOOD,
                            InventoryItem.Status.AVAILABLE, BigDecimal.ZERO).getActualEnd());
            verify(paymentRepository, never()).save(any());
        }

        /** Принять можно только выданный инвентарь. */
        @Test
        @DisplayName("принять можно только выданный инвентарь")
        void returnWrongStatus() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(2), IN_TWO_HOURS, Status.BOOKED);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Принять можно только выданный инвентарь",
                    () -> service.returnItem(7L, null, InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null));
            rental.setStatus(Status.RETURNED);
            refused("Аренда уже закрыта, инвентарь возвращен",
                    () -> service.returnItem(7L, null, InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null));
            notFound("Аренда не найдена",
                    () -> service.returnItem(99L, null, InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null));
            verify(paymentRepository, never()).save(any());
        }

        /** Время возврата проверяется на прошлое и будущее. */
        @Test
        @DisplayName("время возврата проверяется на прошлое и будущее")
        void returnTimeChecks() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(2), NOW.plusHours(2), Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Время возврата не может быть раньше выдачи",
                    () -> service.returnItem(7L, NOW.minusHours(2).minusMinutes(1),
                            InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null));
            refused("Время возврата не может быть в будущем",
                    () -> service.returnItem(7L, NOW.plusMinutes(16),
                            InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null));
            // до 15 минут вперед допускается: форму могли открыть чуть раньше
            assertEquals(NOW.plusMinutes(15), service.returnItem(7L, NOW.plusMinutes(15),
                    InventoryItem.Condition.GOOD, InventoryItem.Status.AVAILABLE, null).getActualEnd());
            verify(paymentRepository, never()).save(any());
        }

        /** Поврежденному инвентарю нужен статус ремонта или списания. */
        @Test
        @DisplayName("поврежденному инвентарю нужен статус ремонта или списания")
        void returnDamaged() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(1), IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Поврежденному инвентарю нужен статус «В ремонте» или «Списана»",
                    () -> service.returnItem(7L, NOW, InventoryItem.Condition.DAMAGED,
                            InventoryItem.Status.AVAILABLE, null));
        }

        /** Штраф за повреждение не может быть отрицательным. */
        @Test
        @DisplayName("штраф за повреждение не может быть отрицательным")
        void returnNegativeFee() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(1), IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            refused("Штраф за повреждение не может быть отрицательным",
                    () -> service.returnItem(7L, NOW, InventoryItem.Condition.GOOD,
                            InventoryItem.Status.AVAILABLE, new BigDecimal("-0.01")));
        }

        /** Для приема нужен тариф категории. */
        @Test
        @DisplayName("для приема нужен тариф категории")
        void returnNeedsTariff() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(1), IN_TWO_HOURS, Status.ACTIVE);
            when(rentalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rental));
            when(tariffRepository.findByCategoryId(1L)).thenReturn(Optional.empty());
            refused("У категории инвентаря не задан тариф",
                    () -> service.returnItem(7L, NOW, InventoryItem.Condition.GOOD,
                            InventoryItem.Status.AVAILABLE, null));
        }

        /** Предварительный штраф и коэффициент для формы приема. */
        @Test
        @DisplayName("предварительный штраф и коэффициент для формы приема")
        void lateFeePreview() {
            Rental rental = rental(7L, ivanov, skiSalomon, NOW.minusHours(2), IN_TWO_HOURS, Status.ACTIVE);
            assertEquals(new BigDecimal("0.00"), service.lateFeeAt(rental, IN_TWO_HOURS));
            assertEquals(new BigDecimal("300.00"), service.lateFeeAt(rental, IN_TWO_HOURS.plusMinutes(1)));
            assertEquals(K, service.lateFeeFactor());
        }
    }

}
