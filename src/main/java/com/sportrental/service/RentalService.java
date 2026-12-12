package com.sportrental.service;

import com.sportrental.exception.ItemNotAvailableException;
import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.exception.ResourceNotFoundException;
import com.sportrental.model.Customer;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.Payment;
import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.model.Tariff;
import com.sportrental.model.User;
import com.sportrental.repository.CustomerRepository;
import com.sportrental.repository.InventoryItemRepository;
import com.sportrental.repository.PaymentRepository;
import com.sportrental.repository.RentalRepository;
import com.sportrental.repository.TariffRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Аренды: оформление, бронирование, выдача, прием, расчет стоимости и штрафов,
 * проверка доступности инвентаря на срок. Все методы, которые меняют данные,
 * транзакционны: при ошибке на любом шаге изменения откатываются целиком.
 * Текущее время берется только из {@link AppTime}, напрямую к часам код не обращается.
 */
@Service
public class RentalService {

    /** Максимальный срок одной аренды в сутках. */
    public static final int MAX_RENTAL_DAYS = 30;

    private static final int MINUTES_PER_DAY = 24 * 60;
    /** Форму могли открыть за несколько минут до отправки, поэтому начало аренды немного опережает текущее время. */
    private static final long START_TOLERANCE_MINUTES = 15;
    /**
     * Форму приема могли открыть за несколько минут до отправки, поэтому время возврата немного
     * опережает текущее.
     */
    private static final long RETURN_TOLERANCE_MINUTES = 15;
    private static final List<Rental.Status> OPEN_STATUSES = List.of(Rental.Status.BOOKED, Rental.Status.ACTIVE);
    private static final DateTimeFormatter NOTE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final String ONLY_BOOKING =
            "Менять и отменять можно только бронь. Выданный инвентарь сначала нужно принять";

    private final RentalRepository rentalRepository;
    private final PaymentRepository paymentRepository;
    private final TariffRepository tariffRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final CustomerRepository customerRepository;
    private final UserService userService;
    private final AppTime time;
    /** Коэффициент K из настроек: цена каждого просроченного часа умножается на него. */
    private final BigDecimal lateFeeFactor;
    /** Сколько открытых броней может быть у одного клиента. */
    private final int maxOpenBookings;
    /** На сколько месяцев вперед можно забронировать инвентарь. */
    private final int bookingHorizonMonths;

    /**
     * Создает службу аренд.
     *
     * @param rentalRepository хранилище аренд
     * @param paymentRepository хранилище платежей
     * @param tariffRepository хранилище тарифов, по нему находится тариф категории единицы
     * @param inventoryItemRepository хранилище единиц инвентаря, из него единицы загружаются с блокировкой строки
     * @param customerRepository хранилище клиентов
     * @param userService служба учетных записей, по ней определяется пользователь, выполняющий действие
     * @param time общий источник времени приложения
     * @param lateFeeFactor коэффициент K из настроек приложения: на него умножается цена каждого просроченного часа
     * @param maxOpenBookings сколько открытых броней может быть у одного клиента, по умолчанию 5
     * @param bookingHorizonMonths на сколько месяцев вперед можно забронировать инвентарь, по умолчанию 2
     */
    public RentalService(RentalRepository rentalRepository,
                         PaymentRepository paymentRepository,
                         TariffRepository tariffRepository,
                         InventoryItemRepository inventoryItemRepository,
                         CustomerRepository customerRepository,
                         UserService userService,
                         AppTime time,
                         @Value("${app.rental.late-fee-factor}") BigDecimal lateFeeFactor,
                         @Value("${app.rental.max-open-bookings:5}") int maxOpenBookings,
                         @Value("${app.rental.booking-horizon-months:2}") int bookingHorizonMonths) {
        this.rentalRepository = rentalRepository;
        this.paymentRepository = paymentRepository;
        this.tariffRepository = tariffRepository;
        this.inventoryItemRepository = inventoryItemRepository;
        this.customerRepository = customerRepository;
        this.userService = userService;
        this.time = time;
        this.lateFeeFactor = lateFeeFactor;
        this.maxOpenBookings = maxOpenBookings;
        this.bookingHorizonMonths = bookingHorizonMonths;
    }

    // ------------------------------------------------------------------ расчеты по формулам

    /**
     * Расчет стоимости по тарифу: число полных суток N, число часов остатка R и итоговая сумма.
     * Стоимость = N × Цена_сутки + min(R × Цена_час, Цена_сутки).
     * Каждый начатый час остатка считается целиком, а остаток не может стоить дороже полных суток.
     * Признак restUsesDayPrice показывает, что в min выбралась цена суток, а не произведение
     * R × Цена_час: в форме вместе с результатом выводится именно та цена, которая сложилась.
     *
     * @param pricePerHour цена часа по тарифу
     * @param pricePerDay цена суток по тарифу
     * @param fullDays число полных суток N в сроке аренды
     * @param restHours число часов R в остатке после полных суток, каждый начатый час считается целиком
     * @param restCost стоимость остатка: произведение R × Цена_час, но не дороже цены суток
     * @param restUsesDayPrice true, если остаток есть и произведение R × Цена_час оказалось не дешевле цены суток, то
     *          есть в min выбралась цена суток; иначе false
     * @param restHoursCost произведение R × Цена_час без ограничения ценой суток
     * @param total итоговая стоимость: N × Цена_сутки плюс стоимость остатка
     */
    public record Estimate(BigDecimal pricePerHour, BigDecimal pricePerDay,
                           long fullDays, long restHours, BigDecimal restCost,
                           boolean restUsesDayPrice, BigDecimal restHoursCost,
                           BigDecimal total) {
    }

    /**
     * Считает стоимость аренды по формуле N × Цена_сутки + min(R × Цена_час, Цена_сутки), где N — число полных суток,
     * а R — число часов остатка, каждый начатый час считается целиком. Если окончание не позже начала, стоимость
     * равна нулю. Денежные суммы округляются до копеек.
     *
     * @param tariff тариф категории единицы с ценами часа и суток
     * @param start начало аренды
     * @param end окончание аренды
     * @return расчет с числом суток, часами остатка и итоговой стоимостью; стоимость нулевая, если окончание не позже
     *          начала
     */
    public static Estimate estimate(Tariff tariff, LocalDateTime start, LocalDateTime end) {
        long minutes = Math.max(Duration.between(start, end).toMinutes(), 0);
        long days = minutes / MINUTES_PER_DAY;
        long hours = ceilDiv(minutes % MINUTES_PER_DAY, 60);
        BigDecimal hourCost = tariff.getPricePerHour().multiply(BigDecimal.valueOf(hours));
        BigDecimal restCost = hourCost.min(tariff.getPricePerDay());
        BigDecimal total = tariff.getPricePerDay().multiply(BigDecimal.valueOf(days)).add(restCost);
        return new Estimate(tariff.getPricePerHour(), tariff.getPricePerDay(),
                days, hours, money(restCost), hours > 0 && hourCost.compareTo(tariff.getPricePerDay()) >= 0,
                money(hourCost), money(total));
    }

    /**
     * Стоимость аренды от начала до планового окончания.
     *
     * @param tariff тариф категории единицы
     * @param start начало аренды
     * @param end плановое окончание аренды
     * @return итоговая стоимость аренды с точностью до копеек; ноль, если окончание не позже начала
     */
    public static BigDecimal calculateCost(Tariff tariff, LocalDateTime start, LocalDateTime end) {
        return estimate(tariff, start, end).total();
    }

    /**
     * Штраф за просрочку: P × Цена_час × K, где P — число просроченных часов,
     * каждый начатый час считается целиком. При возврате в срок штраф равен нулю.
     *
     * @param pricePerHour цена часа по тарифу категории единицы
     * @param plannedEnd плановое окончание аренды, после него начинается просрочка
     * @param actualEnd фактическое время возврата
     * @param factor коэффициент просрочки K из настроек приложения
     * @return штраф за просрочку с точностью до копеек; ноль, если инвентарь возвращен не позже планового срока
     */
    public static BigDecimal calculateLateFee(BigDecimal pricePerHour, LocalDateTime plannedEnd,
                                              LocalDateTime actualEnd, BigDecimal factor) {
        long overdueMinutes = Duration.between(plannedEnd, actualEnd).toMinutes();
        if (overdueMinutes <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return money(pricePerHour.multiply(factor).multiply(BigDecimal.valueOf(ceilDiv(overdueMinutes, 60))));
    }

    /**
     * Делит значение на делитель с округлением вверх: неполный остаток считается целой единицей. Так минуты
     * пересчитываются в часы, и каждый начатый час считается целиком.
     *
     * @param value делимое: например, число минут
     * @param divisor делитель: например, 60 минут в часе
     * @return частное, округленное вверх до целого
     */
    private static long ceilDiv(long value, long divisor) {
        return -Math.floorDiv(-value, divisor);
    }

    /**
     * Округляет денежную сумму до копеек: остается два знака после запятой, половина копейки округляется вверх.
     *
     * @param value сумма, которую округляют
     * @return та же сумма с двумя знаками после запятой
     */
    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ чтение

    /**
     * Все аренды с фильтрами по клиенту и статусу, поиском по клиенту и инвентарю.
     *
     * @param customerId идентификатор клиента — фильтр; null означает всех клиентов
     * @param status статус аренды — фильтр; null означает любой статус
     * @param search строка поиска по имени клиента, названию и инвентарному номеру единицы; пустая строка или null
     *          означают, что фильтр не нужен
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница аренд, подошедших под фильтры; пустая, если совпадений нет; при номере страницы за пределами
     *          списка — последняя существующая страница
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('STAFF','ADMIN')")
    public Page<Rental> search(Long customerId, Rental.Status status, String search, Pageable pageable) {
        return ListParams.fetch(pageable,
                page -> rentalRepository.search(customerId, status, ListParams.pattern(search), page));
    }

    /**
     * История аренд только того клиента, который вошел в систему.
     *
     * @param login логин вошедшего клиента из сеанса
     * @param status статус аренды — фильтр; null означает любой статус
     * @param search строка поиска по имени клиента, названию и инвентарному номеру единицы; пустая строка или null
     *          означают, что фильтр не нужен
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница собственных аренд клиента; у пользователя без карточки клиента история пуста
     * @throws ResourceNotFoundException если учетная запись с таким логином не найдена
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('CLIENT')")
    public Page<Rental> searchOwn(String login, Rental.Status status, String search, Pageable pageable) {
        User user = userService.getCurrent(login);
        Long customerId = user.getCustomer() == null ? Long.valueOf(-1) : user.getCustomer().getId();
        return ListParams.fetch(pageable,
                page -> rentalRepository.search(customerId, status, ListParams.pattern(search), page));
    }

    /**
     * Аренда по номеру. Клиенту открыта только его собственная аренда.
     *
     * @param id идентификатор аренды
     * @param login логин вошедшего пользователя: по его роли решается, доступна ли ему эта аренда
     * @return аренда с этим идентификатором, никогда не null
     * @throws ResourceNotFoundException если аренда или учетная запись пользователя не найдены
     * @throws AccessDeniedException если клиент запрашивает чужую аренду
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Rental get(Long id, String login) {
        return owned(id, login);
    }

    /**
     * Выданная аренда для страницы приема.
     *
     * @param id идентификатор аренды
     * @return выданная аренда, никогда не null
     * @throws OperationNotAllowedException если аренда не выдана: это бронь, истекшая или уже возвращенная аренда
     * @throws ResourceNotFoundException если аренда не найдена
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public Rental getActive(Long id) {
        Rental rental = find(id);
        if (rental.getStatus() != Rental.Status.ACTIVE) {
            throw new OperationNotAllowedException("Принять можно только выданный инвентарь");
        }
        return rental;
    }

    /**
     * Текущее время с точностью до минут: страница аренд отмечает им просроченные возвраты.
     *
     * @return текущие дата и время приложения с отброшенными секундами и наносекундами
     */
    public LocalDateTime currentTime() {
        return time.nowMinute();
    }

    /**
     * Платежи списка аренд одним запросом, ключ — id аренды.
     *
     * @param rentalIds идентификаторы аренд, показанных на странице
     * @return карта «идентификатор аренды — список ее платежей в порядке записи»; аренды без платежей в карту не
     *          входят, при пустом списке она пустая
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Map<Long, List<Payment>> paymentsOf(Collection<Long> rentalIds) {
        Map<Long, List<Payment>> payments = new HashMap<>();
        if (!rentalIds.isEmpty()) {
            for (Payment payment : paymentRepository.findByRentalIdInOrderByIdAsc(rentalIds)) {
                payments.computeIfAbsent(payment.getRental().getId(), key -> new ArrayList<>()).add(payment);
            }
        }
        return payments;
    }

    /**
     * Отметка о занятости для каталога: чем занята каждая единица из списка.
     * Ключ — id единицы, значение вида «выдана до 25.11.2026 18:00». Выданный инвентарь,
     * срок которого уже прошел, отмечается отдельно: он все еще у клиента, пока не принят.
     *
     * @param itemIds идентификаторы единиц инвентаря, показанных на странице каталога или в форме аренды
     * @return карта «идентификатор единицы — отметка о занятости»; свободные единицы в карту не входят, при пустом
     *          списке она пустая
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Map<Long, String> busyNotes(Collection<Long> itemIds) {
        Map<Long, String> notes = new HashMap<>();
        if (itemIds.isEmpty()) {
            return notes;
        }
        LocalDateTime now = time.now();
        for (RentalRepository.OpenRental open : rentalRepository.findOpenByItemIds(itemIds, OPEN_STATUSES)) {
            String note;
            if (open.getStatus() == Rental.Status.ACTIVE) {
                note = open.getPlannedEnd().isAfter(now)
                        ? "выдана до " + NOTE_TIME.format(open.getPlannedEnd())
                        : "не возвращена, срок был " + NOTE_TIME.format(open.getPlannedEnd());
            } else {
                note = "забронирована до " + NOTE_TIME.format(open.getPlannedEnd());
            }
            notes.merge(open.getItemId(), note, (first, second) -> first + ", " + second);
        }
        return notes;
    }

    /**
     * Число открытых броней клиента — для подсказки о лимите в форме бронирования.
     *
     * @param customerId идентификатор клиента; null, если у пользователя нет карточки клиента
     * @return число броней клиента со статусом «Забронирована»; 0, если клиент не задан
     */
    @Transactional(readOnly = true)
    public long openBookings(Long customerId) {
        return customerId == null ? 0 : rentalRepository.countByCustomerIdAndStatus(customerId, Rental.Status.BOOKED);
    }

    /**
     * Возвращает лимит открытых броней для одного клиента из настроек приложения: число нужно форме бронирования для
     * подсказки.
     *
     * @return сколько открытых броней может быть у одного клиента, по умолчанию 5
     */
    public int maxOpenBookings() {
        return maxOpenBookings;
    }

    /**
     * Последний момент, на который еще можно забронировать инвентарь.
     *
     * @return текущее время приложения, увеличенное на горизонт бронирования в месяцах
     */
    public LocalDateTime bookingHorizon() {
        return time.now().plusMonths(bookingHorizonMonths);
    }

    /**
     * Горизонт бронирования в месяцах — для подсказки в форме.
     *
     * @return горизонт бронирования в месяцах, по умолчанию 2
     */
    public int bookingHorizonMonths() {
        return bookingHorizonMonths;
    }

    // ------------------------------------------------------------------ закрытие забытых броней

    /**
     * Закрывает брони, срок которых закончился: они получают статус «Истекла» и освобождают
     * инвентарь. Вызывается ежедневной задачей, при запуске приложения и перед показом
     * страниц аренд, поэтому статус появляется сразу после окончания срока. Возвращает число закрытых броней.
     *
     * @return число броней, получивших статус «Истекла»; 0, если просроченных броней нет
     */
    @Transactional
    public int expireOverdue() {
        return rentalRepository.expireOverdue(Rental.Status.BOOKED, Rental.Status.EXPIRED, time.now());
    }

    // ------------------------------------------------------------------ оформление и бронирование

    /**
     * Предварительный расчет для формы без сохранения: проверяет срок и занятость
     * единицы на интервал и возвращает стоимость, которую клиент видит до подтверждения.
     * При изменении существующей брони срок проверяется по правилам изменения, а сама бронь
     * не мешает собственному пересчету.
     *
     * @param itemId идентификатор единицы инвентаря
     * @param start плановое начало аренды
     * @param end плановое окончание аренды
     * @param excludeRentalId идентификатор изменяемой брони, которая не должна мешать собственному пересчету; null
     *          для новой аренды
     * @param login логин пользователя, от имени которого ведется расчет: клиент может пересчитывать только свою бронь
     * @return расчет стоимости аренды без сохранения; сама аренда при этом не создается
     * @throws OperationNotAllowedException если срок задан неверно, менять можно только бронь или у категории единицы
     *          нет тарифа
     * @throws ItemNotAvailableException если единица не выдается или занята на этот срок
     * @throws ResourceNotFoundException если не найдены единица инвентаря, изменяемая бронь или учетная запись
     *          пользователя
     * @throws AccessDeniedException если клиент пересчитывает чужую бронь
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('CLIENT','STAFF')")
    public Estimate preview(Long itemId, LocalDateTime start, LocalDateTime end, Long excludeRentalId, String login) {
        LocalDateTime now = time.now();
        if (excludeRentalId != null) {
            Rental rental = owned(excludeRentalId, login);
            if (!rental.isEditable()) {
                throw new OperationNotAllowedException(ONLY_BOOKING);
            }
            checkEditTerm(rental, start, end, now);
        } else {
            checkNewTerm(start, end, now);
        }
        InventoryItem item = availableItem(itemId);
        checkFree(item, start, end, excludeRentalId);
        return estimate(tariffOf(item), start, end);
    }

    /**
     * Бронирование клиентом: аренда сохраняется со статусом «Забронирована», оплата проходит при выдаче.
     *
     * @param itemId идентификатор бронируемой единицы инвентаря
     * @param start начало аренды
     * @param end окончание аренды
     * @param login логин клиента, вошедшего в систему
     * @return сохраненная бронь со статусом «Забронирована» и рассчитанной стоимостью
     * @throws OperationNotAllowedException если у учетной записи нет карточки клиента, срок задан неверно, исчерпан
     *          лимит открытых броней или у категории единицы нет тарифа
     * @throws ItemNotAvailableException если единица не выдается или занята на выбранный срок
     * @throws ResourceNotFoundException если не найдены учетная запись клиента или единица инвентаря
     */
    @Transactional
    @PreAuthorize("hasRole('CLIENT')")
    public Rental book(Long itemId, LocalDateTime start, LocalDateTime end, String login) {
        User user = userService.getCurrent(login);
        if (user.getCustomer() == null) {
            throw new OperationNotAllowedException("У учетной записи нет карточки клиента, обратитесь к сотруднику пункта");
        }
        return place(user.getCustomer(), null, itemId, start, end);
    }

    /**
     * Оформление аренды сотрудником: сначала загружаются единица инвентаря с блокировкой строки
     * и клиент, затем проверяется доступность на интервал, считается стоимость и аренда сохраняется.
     * Если начало не позже текущего времени, аренда сразу получает статус «Выдана» и сохраняется
     * вместе с платежом, иначе создается бронь на будущее время.
     *
     * @param customerId идентификатор клиента, которому оформляется аренда
     * @param itemId идентификатор единицы инвентаря
     * @param start начало аренды; если оно не позже текущего времени, инвентарь выдается сразу
     * @param end плановое окончание аренды
     * @param login логин сотрудника, оформляющего аренду; он записывается в аренду как выдавший
     * @return сохраненная аренда: выданная, с платежом за аренду, если начало не позже текущего времени, иначе бронь
     *          на будущее время
     * @throws OperationNotAllowedException если карточка клиента удалена, срок задан неверно, исчерпан лимит открытых
     *          броней или у категории единицы нет тарифа
     * @throws ItemNotAvailableException если единица не выдается или занята на выбранный срок
     * @throws ResourceNotFoundException если не найдены клиент, единица инвентаря или учетная запись сотрудника
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public Rental create(Long customerId, Long itemId, LocalDateTime start, LocalDateTime end, String login) {
        User staff = userService.getCurrent(login);
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Клиент не найден"));
        if (customer.isDeleted()) {
            throw new OperationNotAllowedException("Карточка клиента удалена. Восстановите ее, чтобы оформить аренду");
        }
        return place(customer, staff, itemId, start, end);
    }

    /**
     * Общая часть бронирования и оформления аренды: проверяет срок, блокирует единицу инвентаря, проверяет, свободна
     * ли она, считает стоимость и сохраняет аренду. Если передан сотрудник и начало не позже текущего времени, аренда
     * сразу получает статус «Выдана» и платеж за аренду, иначе создается бронь, для которой проверяется лимит
     * открытых броней клиента.
     *
     * @param customer клиент, для которого оформляется аренда
     * @param staff сотрудник, оформляющий выдачу; null при бронировании клиентом, тогда создается бронь
     * @param itemId идентификатор единицы инвентаря
     * @param start начало аренды
     * @param end окончание аренды
     * @return сохраненная аренда: выданная, с платежом за аренду, или бронь со статусом «Забронирована»
     * @throws OperationNotAllowedException если срок задан неверно, исчерпан лимит открытых броней или у категории
     *          единицы нет тарифа
     * @throws ItemNotAvailableException если единица не выдается или занята на выбранный срок
     * @throws ResourceNotFoundException если единица инвентаря не найдена
     */
    private Rental place(Customer customer, User staff, Long itemId, LocalDateTime start, LocalDateTime end) {
        LocalDateTime now = time.now();
        checkNewTerm(start, end, now);
        boolean issuedNow = staff != null && !start.isAfter(now);
        if (!issuedNow) {
            // бронь на будущее время занимает место в лимите открытых броней клиента
            checkBookingLimit(customer);
        }
        InventoryItem item = lockAvailableItem(itemId);
        checkFree(item, start, end, null);

        Rental rental = new Rental();
        rental.setCustomer(customer);
        rental.setItem(item);
        rental.setStartTime(start);
        rental.setPlannedEnd(end);
        rental.setTotalCost(calculateCost(tariffOf(item), start, end));
        rental.setStatus(issuedNow ? Rental.Status.ACTIVE : Rental.Status.BOOKED);
        rental.setStaffUser(issuedNow ? staff : null);
        Rental saved = rentalRepository.save(rental);
        if (issuedNow) {
            addPayment(saved, saved.getTotalCost(), Payment.Kind.RENT, now);
        }
        return saved;
    }

    /**
     * Изменение срока или единицы брони. Менять можно только бронь, выданную аренду не трогают.
     * Истекшая бронь после изменения снова становится обычной и занимает место в лимите клиента.
     * Возвращает true, только если единица или срок действительно изменились: по этому признаку
     * страница решает, показывать ли сообщение «Изменения сохранены».
     *
     * @param id идентификатор изменяемой брони
     * @param itemId идентификатор единицы инвентаря, на которую переносится бронь; можно оставить прежнюю единицу
     * @param start новое начало брони
     * @param end новое окончание брони
     * @param login логин пользователя, меняющего бронь: клиент может менять только свою бронь
     * @return true, если единица или срок изменились и изменения сохранены; false, если данные совпали с прежними
     * @throws OperationNotAllowedException если аренда не является броней, новый срок задан неверно, исчерпан лимит
     *          открытых броней или у категории единицы нет тарифа
     * @throws ItemNotAvailableException если новая единица не выдается или занята на новый срок
     * @throws ResourceNotFoundException если не найдены аренда, учетная запись пользователя или новая единица
     *          инвентаря
     * @throws AccessDeniedException если клиент меняет чужую бронь
     */
    @Transactional
    @PreAuthorize("hasAnyRole('CLIENT','STAFF')")
    public boolean update(Long id, Long itemId, LocalDateTime start, LocalDateTime end, String login) {
        Rental rental = editable(id, login);
        LocalDateTime now = time.now();
        checkEditTerm(rental, start, end, now);
        if (rental.getStatus() == Rental.Status.EXPIRED) {
            checkBookingLimit(rental.getCustomer());
        }
        InventoryItem item = lockAvailableItem(itemId);
        checkFree(item, start, end, rental.getId());
        boolean changed = !Objects.equals(item.getId(), rental.getItem().getId())
                || !start.equals(rental.getStartTime())
                || !end.equals(rental.getPlannedEnd());
        if (changed) {
            rental.setItem(item);
            rental.setStartTime(start);
            rental.setPlannedEnd(end);
            rental.setTotalCost(calculateCost(tariffOf(item), start, end));
            rental.setStatus(Rental.Status.BOOKED);
        }
        return changed;
    }

    /**
     * Отмена брони, в том числе истекшей. Удалить можно только бронь, по которой еще нет платежей.
     *
     * @param id идентификатор отменяемой брони
     * @param login логин пользователя, отменяющего бронь: клиент может отменить только свою бронь
     * @throws OperationNotAllowedException если аренда не является броней, например уже выдана
     * @throws AccessDeniedException если клиент отменяет чужую бронь
     * @throws ResourceNotFoundException если аренда или учетная запись пользователя не найдены
     */
    @Transactional
    @PreAuthorize("hasAnyRole('CLIENT','STAFF')")
    public void delete(Long id, String login) {
        rentalRepository.delete(editable(id, login));
    }

    // ------------------------------------------------------------------ выдача и прием

    /**
     * Выдача забронированного инвентаря: фиксируется сотрудник и фактическое время выдачи,
     * стоимость пересчитывается от выдачи до планового возврата, записывается платеж за аренду.
     * Строка аренды блокируется до конца транзакции: два одновременных запроса на выдачу
     * выстраиваются в очередь, и второй видит уже выданную аренду и ничего не начисляет.
     *
     * @param id идентификатор брони, по которой выдается инвентарь
     * @param login логин сотрудника, выполняющего выдачу; он записывается в аренду
     * @return аренда со статусом «Выдана», временем выдачи и пересчитанной стоимостью
     * @throws OperationNotAllowedException если аренда уже выдана или закрыта, является истекшей бронью, срок брони
     *          уже прошел либо у категории единицы нет тарифа
     * @throws ItemNotAvailableException если единица инвентаря больше не выдается
     * @throws ResourceNotFoundException если не найдены аренда, единица инвентаря или учетная запись сотрудника
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public Rental issue(Long id, String login) {
        Rental rental = findForUpdate(id);
        switch (rental.getStatus()) {
            case ACTIVE -> throw new OperationNotAllowedException("Инвентарь уже выдан, повторная выдача не нужна");
            case RETURNED -> throw new OperationNotAllowedException("Аренда уже закрыта, инвентарь возвращен");
            case EXPIRED -> throw new OperationNotAllowedException(
                    "Срок бронирования истек. Измените срок брони или удалите ее");
            default -> {
                // забронированную аренду можно выдать
            }
        }
        LocalDateTime now = time.nowMinute();
        if (!now.isBefore(rental.getPlannedEnd())) {
            throw new OperationNotAllowedException("Срок бронирования истек. Измените срок брони или удалите ее");
        }
        InventoryItem item = lockAvailableItem(rental.getItem().getId());
        rental.setStaffUser(userService.getCurrent(login));
        rental.setStartTime(now);
        rental.setTotalCost(calculateCost(tariffOf(item), now, rental.getPlannedEnd()));
        rental.setStatus(Rental.Status.ACTIVE);
        addPayment(rental, rental.getTotalCost(), Payment.Kind.RENT, now);
        return rental;
    }

    /**
     * Прием инвентаря: фиксируется фактическое время возврата, состояние инвентаря и его статус.
     * Если возврат позже планового, начисляется штраф за просрочку, штраф за повреждение
     * сотрудник вносит вручную. Платежи сохраняются в одной транзакции с изменением аренды,
     * а строка аренды блокируется до конца транзакции, поэтому повторный запрос не начислит
     * штрафы второй раз.
     *
     * @param id идентификатор выданной аренды
     * @param actualEnd фактическое время возврата; null означает текущее время
     * @param condition состояние единицы инвентаря после возврата, определенное при осмотре
     * @param itemStatus статус единицы инвентаря после возврата
     * @param damageFee штраф за повреждение, внесенный сотрудником; null или ноль означают, что штрафа нет
     * @return аренда со статусом «Возвращена», фактическим временем возврата и начисленными платежами
     * @throws OperationNotAllowedException если аренда не выдана, время возврата раньше выдачи или в будущем,
     *          поврежденному инвентарю оставлен статус «Доступна», штраф отрицательный или у категории единицы нет
     *          тарифа
     * @throws ResourceNotFoundException если аренда или единица инвентаря не найдены
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public Rental returnItem(Long id, LocalDateTime actualEnd, InventoryItem.Condition condition,
                             InventoryItem.Status itemStatus, BigDecimal damageFee) {
        Rental rental = findForUpdate(id);
        if (rental.getStatus() != Rental.Status.ACTIVE) {
            throw new OperationNotAllowedException(rental.getStatus() == Rental.Status.RETURNED
                    ? "Аренда уже закрыта, инвентарь возвращен" : "Принять можно только выданный инвентарь");
        }
        LocalDateTime now = time.now();
        if (actualEnd == null) {
            actualEnd = now;
        }
        if (actualEnd.isBefore(rental.getStartTime())) {
            throw new OperationNotAllowedException("Время возврата не может быть раньше выдачи");
        }
        if (actualEnd.isAfter(now.plusMinutes(RETURN_TOLERANCE_MINUTES))) {
            throw new OperationNotAllowedException("Время возврата не может быть в будущем");
        }
        if (condition == InventoryItem.Condition.DAMAGED && itemStatus == InventoryItem.Status.AVAILABLE) {
            throw new OperationNotAllowedException("Поврежденному инвентарю нужен статус «В ремонте» или «Списана»");
        }
        if (damageFee != null && damageFee.signum() < 0) {
            throw new OperationNotAllowedException("Штраф за повреждение не может быть отрицательным");
        }
        InventoryItem item = lockItem(rental.getItem().getId());
        Tariff tariff = tariffOf(item);
        BigDecimal lateFee = calculateLateFee(tariff.getPricePerHour(), rental.getPlannedEnd(), actualEnd, lateFeeFactor);
        if (lateFee.signum() > 0) {
            addPayment(rental, lateFee, Payment.Kind.LATE_FEE, now);
        }
        if (damageFee != null && damageFee.signum() > 0) {
            addPayment(rental, damageFee, Payment.Kind.DAMAGE_FEE, now);
        }
        rental.setActualEnd(actualEnd);
        rental.setStatus(Rental.Status.RETURNED);
        item.setCondition(condition);
        item.setStatus(itemStatus);
        return rental;
    }

    /**
     * Штраф за просрочку, который получится при указанном времени возврата: для подсказки в форме приема.
     *
     * @param rental выданная аренда, для которой проверяется время возврата
     * @param actualEnd проверяемое время возврата
     * @return штраф за просрочку с точностью до копеек; ноль, если возврат не позже планового срока
     * @throws OperationNotAllowedException если у категории единицы нет тарифа
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public BigDecimal lateFeeAt(Rental rental, LocalDateTime actualEnd) {
        return calculateLateFee(tariffOf(rental.getItem()).getPricePerHour(),
                rental.getPlannedEnd(), actualEnd, lateFeeFactor);
    }

    /**
     * Коэффициент просрочки K из настроек приложения.
     *
     * @return коэффициент просрочки K, на который умножается цена каждого просроченного часа
     */
    public BigDecimal lateFeeFactor() {
        return lateFeeFactor;
    }

    // ------------------------------------------------------------------ вспомогательные методы

    /**
     * Загружает аренду по идентификатору без блокировки строки. Если аренды с таким идентификатором нет,
     * выбрасывается ResourceNotFoundException.
     *
     * @param id идентификатор аренды
     * @return аренда с этим идентификатором, никогда не null
     * @throws ResourceNotFoundException если аренда не найдена
     */
    private Rental find(Long id) {
        return rentalRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Аренда не найдена"));
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    /**
     * Аренда с блокировкой строки до конца транзакции. После захвата блокировки состояние
     * перечитывается из базы: если эта же аренда уже была загружена раньше в запросе (контекст
     * персистентности открыт на весь запрос), без перечитывания второй одновременный запрос
     * увидел бы устаревший статус и начислил бы платежи повторно.
     *
     * @param id идентификатор аренды
     * @return аренда с актуальным состоянием из базы, никогда не null
     * @throws ResourceNotFoundException если аренда не найдена
     */
    private Rental findForUpdate(Long id) {
        Rental rental = rentalRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Аренда не найдена"));
        entityManager.refresh(rental);
        return rental;
    }

    /**
     * Аренда, доступная пользователю: клиенту только его собственная.
     *
     * @param id идентификатор аренды
     * @param login логин пользователя: по его роли решается, доступна ли ему эта аренда
     * @return аренда с этим идентификатором, никогда не null
     * @throws ResourceNotFoundException если аренда или учетная запись пользователя не найдены
     * @throws AccessDeniedException если клиент запрашивает чужую аренду
     */
    private Rental owned(Long id, String login) {
        Rental rental = find(id);
        User user = userService.getCurrent(login);
        if (user.hasRole(Role.CLIENT)) {
            requireOwner(rental, user);
        }
        return rental;
    }

    /**
     * Бронь, которую текущий пользователь имеет право менять или отменять.
     *
     * @param id идентификатор брони
     * @param login логин пользователя, который меняет или отменяет бронь
     * @return бронь, доступная этому пользователю, никогда не null
     * @throws OperationNotAllowedException если аренда не является броней, например уже выдана
     * @throws ResourceNotFoundException если аренда или учетная запись пользователя не найдены
     * @throws AccessDeniedException если клиент запрашивает чужую аренду
     */
    private Rental editable(Long id, String login) {
        Rental rental = owned(id, login);
        if (!rental.isEditable()) {
            throw new OperationNotAllowedException(ONLY_BOOKING);
        }
        return rental;
    }

    /**
     * Отказ в доступе к чужой аренде: текст покажет страница 403.
     *
     * @param rental аренда, к которой обращается клиент
     * @param user учетная запись клиента: по ее карточке клиента проверяется принадлежность аренды
     * @throws AccessDeniedException если у пользователя нет карточки клиента или аренда оформлена на другого клиента
     */
    private static void requireOwner(Rental rental, User user) {
        boolean owner = user.getCustomer() != null
                && user.getCustomer().getId().equals(rental.getCustomer().getId());
        if (!owner) {
            throw new AccessDeniedException("Доступ к чужой аренде закрыт");
        }
    }

    /**
     * Срок новой аренды: даты заданы, окончание позже начала, срок не длиннее 30 суток,
     * начало не раньше текущего времени (задним числом аренду не оформляют) и не дальше
     * горизонта бронирования.
     *
     * @param start плановое начало аренды
     * @param end плановое окончание аренды
     * @param now текущее время приложения
     * @throws OperationNotAllowedException если срок задан неверно, начало раньше текущего времени или дальше
     *          горизонта бронирования
     */
    private void checkNewTerm(LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        checkDates(start, end);
        if (start.isBefore(now.minusMinutes(START_TOLERANCE_MINUTES).truncatedTo(ChronoUnit.MINUTES))) {
            throw new OperationNotAllowedException("Дата и время начала аренды не могут быть раньше текущего времени");
        }
        checkHorizon(start, now);
    }

    /**
     * Срок изменяемой брони: окончание позже текущего времени, срок не длиннее 30 суток,
     * начало не дальше горизонта. Начало разрешено оставить в прошлом, только если бронь уже
     * началась: так можно исправить ошибку в дате на следующий день или продлить начатую бронь.
     * Перенести еще не начавшуюся бронь на прошедшее время нельзя, как и оформить аренду задним числом.
     *
     * @param rental изменяемая бронь: по ней решается, началась ли бронь
     * @param start новое начало брони
     * @param end новое окончание брони
     * @param now текущее время приложения
     * @throws OperationNotAllowedException если срок задан неверно, не начавшаяся бронь переносится на прошедшее
     *          время или окончание не позже текущего времени
     */
    private void checkEditTerm(Rental rental, LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        checkDates(start, end);
        boolean started = !rental.getStartTime().isAfter(now);
        if (!started && start.isBefore(now.truncatedTo(ChronoUnit.MINUTES))) {
            throw new OperationNotAllowedException(
                    "Начало брони, которая еще не началась, не может быть раньше текущего времени");
        }
        if (!end.isAfter(now)) {
            throw new OperationNotAllowedException("Окончание брони должно быть позже текущего времени");
        }
        checkHorizon(start, now);
    }

    /**
     * Проверяет срок аренды: обе даты заданы, окончание позже начала, срок не длиннее 30 суток. При нарушении
     * выбрасывается OperationNotAllowedException с текстом запрета.
     *
     * @param start плановое начало аренды
     * @param end плановое окончание аренды
     * @throws OperationNotAllowedException если хотя бы одна дата не задана, окончание не позже начала или срок
     *          длиннее 30 суток
     */
    private static void checkDates(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            throw new OperationNotAllowedException("Укажите дату и время начала и окончания аренды");
        }
        if (!end.isAfter(start)) {
            throw new OperationNotAllowedException("Окончание аренды должно быть позже начала");
        }
        if (Duration.between(start, end).compareTo(Duration.ofDays(MAX_RENTAL_DAYS)) > 0) {
            throw new OperationNotAllowedException("Срок аренды не может превышать " + MAX_RENTAL_DAYS + " суток");
        }
    }

    /**
     * Горизонт бронирования: начинать аренду можно не позднее чем за заданное число месяцев.
     *
     * @param start начало аренды, которое проверяется
     * @param now текущее время приложения, к которому прибавляется горизонт бронирования
     * @throws OperationNotAllowedException если начало позже границы горизонта бронирования
     */
    private void checkHorizon(LocalDateTime start, LocalDateTime now) {
        LocalDateTime limit = now.plusMonths(bookingHorizonMonths);
        if (start.isAfter(limit)) {
            throw new OperationNotAllowedException("Бронировать можно не позднее чем за "
                    + bookingHorizonMonths + " месяца, то есть с начала не позже " + NOTE_TIME.format(limit));
        }
    }

    /**
     * Лимит открытых броней у одного клиента.
     *
     * @param customer клиент, число открытых броней которого проверяется
     * @throws OperationNotAllowedException если у клиента уже предельное число открытых броней
     */
    private void checkBookingLimit(Customer customer) {
        long open = rentalRepository.countByCustomerIdAndStatus(customer.getId(), Rental.Status.BOOKED);
        if (open >= maxOpenBookings) {
            throw new OperationNotAllowedException("У клиента «" + customer.getFullName() + "» уже "
                    + open + " открытых броней, это максимум. Дождитесь выдачи или отмените одну из броней");
        }
    }

    /**
     * Загружает единицу инвентаря без блокировки строки и проверяет, что ее статус «доступна»: только такая единица
     * выдается, если свободна на нужный срок.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return единица инвентаря со статусом «доступна», никогда не null
     * @throws ResourceNotFoundException если единица инвентаря не найдена
     * @throws ItemNotAvailableException если статус единицы не «доступна», тогда она не выдается
     */
    private InventoryItem availableItem(Long itemId) {
        InventoryItem item = inventoryItemRepository.findById(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Единица инвентаря не найдена"));
        if (item.getStatus() != InventoryItem.Status.AVAILABLE) {
            throw new ItemNotAvailableException(
                    "«" + item.getName() + "» сейчас не выдается: статус «" + item.getStatus().getLabel() + "»");
        }
        return item;
    }

    /**
     * Загружает единицу с блокировкой строки до конца транзакции. Две одновременные заявки
     * на одну единицу выстраиваются в очередь, и вторая проверяет занятость уже после первой.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return заблокированная единица инвентаря со статусом «доступна», никогда не null
     * @throws ResourceNotFoundException если единица инвентаря не найдена
     * @throws ItemNotAvailableException если статус единицы не «доступна», тогда она не выдается
     */
    private InventoryItem lockAvailableItem(Long itemId) {
        InventoryItem item = lockItem(itemId);
        if (item.getStatus() != InventoryItem.Status.AVAILABLE) {
            throw new ItemNotAvailableException(
                    "«" + item.getName() + "» сейчас не выдается: статус «" + item.getStatus().getLabel() + "»");
        }
        return item;
    }

    /**
     * Загружает единицу инвентаря с блокировкой строки до конца транзакции: одновременные запросы к той же единице
     * выстраиваются в очередь и меняют ее по очереди.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return единица инвентаря, никогда не null
     * @throws ResourceNotFoundException если единица инвентаря не найдена
     */
    private InventoryItem lockItem(Long itemId) {
        return inventoryItemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Единица инвентаря не найдена"));
    }

    /**
     * Проверка доступности одним запросом: нет ли брони или выданной аренды, мешающей интервалу.
     * Выданный инвентарь считается занятым и после планового срока, пока его не примут.
     *
     * @param item единица инвентаря, занятость которой проверяется
     * @param start начало проверяемого срока
     * @param end окончание проверяемого срока
     * @param excludeId идентификатор изменяемой брони, которую проверка не учитывает; null для новой аренды
     * @throws ItemNotAvailableException если на этот срок есть бронь или выданная аренда
     */
    private void checkFree(InventoryItem item, LocalDateTime start, LocalDateTime end, Long excludeId) {
        long conflicts = rentalRepository.countOverlapping(item.getId(), OPEN_STATUSES, Rental.Status.ACTIVE,
                start, end, excludeId);
        if (conflicts > 0) {
            throw new ItemNotAvailableException("«" + item.getName() + "» уже занята на выбранный срок"
                    + " (с " + NOTE_TIME.format(start) + " по " + NOTE_TIME.format(end) + "). Выберите другие даты");
        }
    }

    /**
     * Находит тариф категории, к которой относится единица инвентаря: по нему считается стоимость аренды и штраф за
     * просрочку. Если у категории нет тарифа, выбрасывается OperationNotAllowedException.
     *
     * @param item единица инвентаря, для которой нужен тариф
     * @return тариф категории единицы инвентаря, никогда не null
     * @throws OperationNotAllowedException если у категории единицы не задан тариф
     */
    private Tariff tariffOf(InventoryItem item) {
        return tariffRepository.findByCategoryId(item.getCategory().getId())
                .orElseThrow(() -> new OperationNotAllowedException(
                        "У категории инвентаря не задан тариф"));
    }

    /**
     * Записывает платеж по аренде: сумма округляется до копеек, платеж связывается с арендой и сохраняется в
     * хранилище.
     *
     * @param rental аренда, по которой проводится платеж
     * @param amount сумма платежа до округления
     * @param kind вид платежа: оплата аренды или один из штрафов
     * @param paidAt время проведения платежа
     * @return сохраненный платеж
     */
    private Payment addPayment(Rental rental, BigDecimal amount, Payment.Kind kind, LocalDateTime paidAt) {
        Payment payment = new Payment();
        payment.setRental(rental);
        payment.setAmount(money(amount));
        payment.setKind(kind);
        payment.setPaidAt(paidAt);
        return paymentRepository.save(payment);
    }

}
