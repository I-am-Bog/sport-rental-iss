package com.sportrental.repository;

import com.sportrental.model.InventoryItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Хранилище единиц инвентаря. Кроме обычного чтения и записи содержит каталог с поиском и фильтрами, проверку
 * уникальности инвентарного номера, подсчет единиц по категориям и загрузку единицы с блокировкой строки на время
 * изменения.
 */
public interface InventoryItemRepository extends JpaRepository<InventoryItem, Long> {

    /**
     * Каталог с поиском и фильтрами. Строка поиска сравнивается с названием,
     * инвентарным номером и размером, фильтры задаются по категории, состоянию и статусу.
     * Параметр search содержит символы подстановки % и приведен к нижнему регистру, пустой
     * поиск передается как null. Значение связывается как параметр, поэтому введенный текст
     * никогда не попадает в текст запроса.
     *
     * @param search готовый шаблон LIKE с символами % по краям и экранированными знаками % и _; null, если поиск пуст
     * @param categoryId идентификатор категории, по которой отбираются единицы; null, если фильтр по категории не
     *          задан
     * @param condition физическое состояние, по которому отбираются единицы; null, если фильтр по состоянию не задан
     * @param status статус, по которому отбираются единицы; null, если фильтр по статусу не задан
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница с единицами, подходящими под поиск и фильтры; страница без записей, если совпадений нет
     */
    @Query("""
            select i from InventoryItem i
            left join i.category c
            left join c.tariff t
            where (:search is null
                   or i.name ilike :search escape '\\'
                   or i.inventoryNumber ilike :search escape '\\'
                   or i.size ilike :search escape '\\')
              and (:categoryId is null or c.id = :categoryId)
              and (:condition is null or i.condition = :condition)
              and (:status is null or i.status = :status)
            """)
    Page<InventoryItem> search(@Param("search") String search,
                               @Param("categoryId") Long categoryId,
                               @Param("condition") InventoryItem.Condition condition,
                               @Param("status") InventoryItem.Status status,
                               Pageable pageable);

    /**
     * Загружает единицы инвентаря с заданным статусом по алфавиту названий. Со статусом «доступна» это список единиц,
     * которые можно выдать.
     *
     * @param status статус единиц, например AVAILABLE для доступных к выдаче
     * @return список единиц с заданным статусом по возрастанию названия; пустой список, если таких единиц нет
     */
    List<InventoryItem> findByStatusOrderByName(InventoryItem.Status status);

    /**
     * Единица инвентаря по номеру без учета регистра, для проверки уникальности номера.
     *
     * @param inventoryNumber искомый инвентарный номер в любом регистре
     * @return единица инвентаря с таким номером или Optional.empty, если номер свободен
     */
    Optional<InventoryItem> findByInventoryNumberIgnoreCase(String inventoryNumber);

    /**
     * Число единиц инвентаря в каждой категории: id категории и количество.
     *
     * @return строки из двух элементов: идентификатор категории и число единиц в ней; пустой список, если инвентаря
     *          нет
     */
    @Query("select i.category.id, count(i) from InventoryItem i group by i.category.id")
    List<Object[]> countByCategory();

    /**
     * Загружает единицу инвентаря с блокировкой строки до конца транзакции.
     *
     * @param id идентификатор единицы инвентаря
     * @return единица инвентаря с блокировкой строки или Optional.empty, если единицы с таким идентификатором нет
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InventoryItem i where i.id = :id")
    Optional<InventoryItem> findByIdForUpdate(@Param("id") Long id);

}
