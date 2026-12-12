package com.sportrental.repository;

import com.sportrental.model.Rental;
import com.sportrental.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Хранилище аренд. Кроме обычного чтения и записи содержит поиск с фильтрами, проверку занятости единицы инвентаря на
 * срок, загрузку аренды с блокировкой строки, закрытие истекших броней и подсчеты для статистики.
 */
public interface RentalRepository extends JpaRepository<Rental, Long> {

    /** Строка агрегата «категория и число аренд» для статистики. */
    interface CategoryCount {
        /**
         * Возвращает название категории, к которой относятся аренды.
         *
         * @return название категории инвентаря
         */
        String getCategory();

        /**
         * Возвращает число аренд этой категории, начавшихся в заданном периоде.
         *
         * @return число аренд категории за период
         */
        Long getRentals();
    }

    /**
     * Число аренд единицы, которые мешают новому сроку от start до end. Бронь мешает, когда
     * ее интервал пересекается с новым (начало одной раньше конца другой, а конец первой позже
     * начала второй). Выданный инвентарь мешает любому новому сроку, который начинается до его
     * возврата: даже если плановый срок уже прошел, инвентарь все еще у клиента. Истекшие брони
     * единицу не занимают. excludeId исключает саму аренду при изменении брони.
     *
     * @param itemId идентификатор единицы инвентаря, занятость которой проверяется
     * @param openStatuses статусы аренд, которые занимают единицу: «забронирована» и «выдана»
     * @param issued статус выданной аренды; такая аренда мешает любому новому сроку, даже начатому после ее планового
     *          окончания
     * @param start начало нового срока аренды; бронь, кончающаяся точно в это время, пересечением не считается
     * @param end окончание нового срока аренды; аренда, начинающаяся точно в это время, пересечением не считается
     * @param excludeId идентификатор аренды, которую не нужно считать при ее собственном пересчете; null, если
     *          исключать нечего
     * @return число открытых аренд единицы, пересекающихся с новым сроком; нуль, если единица свободна на этот срок
     */
    @Query("""
            select count(r) from Rental r
            where r.item.id = :itemId
              and r.status in :openStatuses
              and r.startTime < :end
              and (r.status = :issued or r.plannedEnd > :start)
              and (:excludeId is null or r.id <> :excludeId)
            """)
    long countOverlapping(@Param("itemId") Long itemId,
                          @Param("openStatuses") Collection<Rental.Status> openStatuses,
                          @Param("issued") Rental.Status issued,
                          @Param("start") LocalDateTime start,
                          @Param("end") LocalDateTime end,
                          @Param("excludeId") Long excludeId);

    /** Строка результата: единица инвентаря, статус ее открытой аренды и плановый срок. */
    interface OpenRental {

        /**
         * Возвращает идентификатор единицы инвентаря, у которой есть открытая аренда.
         *
         * @return идентификатор единицы инвентаря
         */
        Long getItemId();

        /**
         * Возвращает статус открытой аренды единицы, по нему каталог различает бронь и выданный инвентарь.
         *
         * @return статус аренды: «забронирована» или «выдана»
         */
        Rental.Status getStatus();

        /**
         * Возвращает плановое время окончания открытой аренды, оно входит в отметку о занятости в каталоге.
         *
         * @return плановое время возврата инвентаря по открытой аренде
         */
        LocalDateTime getPlannedEnd();

    }

    /**
     * Открытые аренды единиц из списка, для отметки «занята» в каталоге.
     *
     * @param itemIds идентификаторы единиц инвентаря, занятость которых проверяется
     * @param openStatuses статусы аренд, которые занимают единицу: «забронирована» и «выдана»
     * @return строки открытых аренд по возрастанию планового срока; пустой список, если у перечисленных единиц нет
     *          открытых аренд
     */
    @Query("""
            select r.item.id as itemId, r.status as status, r.plannedEnd as plannedEnd
            from Rental r
            where r.item.id in :itemIds and r.status in :openStatuses
            order by r.plannedEnd
            """)
    List<OpenRental> findOpenByItemIds(@Param("itemIds") Collection<Long> itemIds,
                                       @Param("openStatuses") Collection<Rental.Status> openStatuses);

    /**
     * Аренды с фильтрами: аренды одного клиента, статус, поиск по имени клиента,
     * названию или инвентарному номеру единицы. Параметр search содержит символы %,
     * приведен к нижнему регистру, а пустой поиск передается как null.
     *
     * @param customerId идентификатор клиента, аренды которого выбираются; null, если фильтр по клиенту не задан
     * @param status статус, по которому отбираются аренды; null, если фильтр по статусу не задан
     * @param search готовый шаблон LIKE с символами % по краям и экранированными знаками % и _, им сравниваются имя
     *          клиента, название и инвентарный номер единицы; null, если поиск пуст
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница с арендами, подходящими под фильтры; страница без записей, если аренд не найдено
     */
    @Query("""
            select r from Rental r
            join r.customer c
            join r.item i
            where (:customerId is null or c.id = :customerId)
              and (:status is null or r.status = :status)
              and (:search is null
                   or c.fullName ilike :search escape '\\'
                   or i.name ilike :search escape '\\'
                   or i.inventoryNumber ilike :search escape '\\')
            """)
    Page<Rental> search(@Param("customerId") Long customerId,
                        @Param("status") Rental.Status status,
                        @Param("search") String search,
                        Pageable pageable);

    /**
     * Аренда с блокировкой строки до конца транзакции: выдача и прием не могут пройти дважды одновременно.
     *
     * @param id идентификатор аренды
     * @return аренда с блокировкой строки или Optional.empty, если аренды с таким идентификатором нет
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Rental r where r.id = :id")
    Optional<Rental> findByIdForUpdate(@Param("id") Long id);

    /**
     * Число броней клиента в заданном статусе: для ограничения числа открытых броней.
     *
     * @param customerId идентификатор клиента
     * @param status статус, в котором считаются аренды; для лимита открытых броней передается «забронирована»
     * @return число аренд клиента в этом статусе; нуль, если таких аренд нет
     */
    long countByCustomerIdAndStatus(Long customerId, Rental.Status status);

    /**
     * Есть ли у клиента аренды в одном из перечисленных статусов.
     *
     * @param customerId идентификатор клиента
     * @param statuses статусы аренд, которые ищутся, например «забронирована» и «выдана»
     * @return истина, если у клиента есть хотя бы одна аренда в одном из статусов; иначе ложь
     */
    boolean existsByCustomerIdAndStatusIn(Long customerId, Collection<Rental.Status> statuses);

    /**
     * Закрывает все брони, срок которых закончился: они получают статус «Истекла». Возвращает число закрытых броней.
     *
     * @param booked статус брони, то есть исходный статус закрываемых аренд
     * @param expired статус, который получают истекшие брони
     * @param now текущее время; закрываются брони с плановым сроком не позже него
     * @return число закрытых броней; нуль, если истекших броней не было
     */
    @Modifying
    @Query("update Rental r set r.status = :expired where r.status = :booked and r.plannedEnd <= :now")
    int expireOverdue(@Param("booked") Rental.Status booked,
                      @Param("expired") Rental.Status expired,
                      @Param("now") LocalDateTime now);

    /**
     * Проверяет, есть ли хотя бы одна аренда, которую оформил сотрудник.
     *
     * @param user учетная запись сотрудника
     * @return истина, если сотрудник оформил хотя бы одну аренду; иначе ложь
     */
    boolean existsByStaffUser(User user);

    /**
     * Начало и фактический конец завершенных аренд за период, для среднего времени аренды.
     *
     * @param status статус аренд, для которых читаются сроки; для среднего времени это «возвращена»
     * @param from начало периода по фактическому времени возврата; аренды с возвратом раньше не учитываются
     * @param to конец периода; аренды с возвратом в этот момент не учитываются
     * @return строки из двух элементов: время начала и фактического возврата аренды; пустой список, если за период
     *          таких аренд нет
     */
    @Query("""
            select r.startTime, r.actualEnd from Rental r
            where r.status = :status and r.actualEnd >= :from and r.actualEnd < :to
            """)
    List<Object[]> findStartAndEndByStatus(@Param("status") Rental.Status status,
                                           @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to);

    /**
     * Число аренд по категориям за период, по убыванию. Истекшие брони арендами не считаются.
     *
     * @param from начало периода по времени начала аренды; аренды, начавшиеся раньше, не учитываются
     * @param to конец периода; аренды с началом в этот момент не учитываются
     * @param expired статус, который не считается арендой; передается «истекла»
     * @return строки с названием категории и числом аренд по убыванию числа; пустой список, если за период не было
     *          аренд
     */
    @Query("""
            select c.name as category, count(r) as rentals
            from Rental r
            join r.item i
            join i.category c
            where r.startTime >= :from and r.startTime < :to and r.status <> :expired
            group by c.name
            order by count(r) desc
            """)
    List<CategoryCount> countRentalsByCategory(@Param("from") LocalDateTime from,
                                               @Param("to") LocalDateTime to,
                                               @Param("expired") Rental.Status expired);

}
